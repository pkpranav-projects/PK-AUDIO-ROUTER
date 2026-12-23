use std::sync::Arc;
use std::thread;
use std::time::{Duration, Instant};

use ar_engine::devices::{Dir, Role, default_device_id};

/// Events forwarded from OS audio notification callbacks to the service thread.
#[derive(Debug, Clone)]
pub enum WinNotification {
    DevicesChanged,
    DefaultRenderChanged {
        role: Role,
        device_id: Option<String>,
    },
    DefaultCaptureChanged {
        role: Role,
        device_id: Option<String>,
    },
}

type NotifyCallback = Arc<dyn Fn(WinNotification) + Send + Sync>;

#[cfg(target_os = "windows")]
mod imp {
    use anyhow::Context;
    use ar_engine::devices::Role;
    use windows::Win32::Devices::Properties::DEVPKEY_Device_EnumeratorName;
    use windows::Win32::Foundation::PROPERTYKEY;
    use windows::Win32::Media::Audio::{
        DEVICE_STATE, EDataFlow, ERole, IMMDeviceEnumerator, IMMNotificationClient,
        IMMNotificationClient_Impl, MMDeviceEnumerator, PKEY_AudioEndpoint_FormFactor, eCapture,
        eCommunications, eConsole, eMultimedia, eRender,
    };
    use windows::Win32::System::Com::StructuredStorage::{
        PropVariantClear, PropVariantToStringAlloc, PropVariantToUInt32,
    };
    use windows::Win32::System::Com::{CLSCTX_ALL, CoCreateInstance, CoTaskMemFree, STGM_READ};
    use windows::Win32::System::SystemInformation::GetLocalTime;
    use windows::Win32::System::Variant::VT_EMPTY;
    use windows::Win32::UI::Shell::PropertiesSystem::IPropertyStore;
    use windows_core::{GUID, HSTRING, PCWSTR, implement};

    use super::{NotifyCallback, WinNotification};

    const PKEY_ENUMERATOR_NAME: PROPERTYKEY = PROPERTYKEY {
        fmtid: DEVPKEY_Device_EnumeratorName.fmtid,
        pid: DEVPKEY_Device_EnumeratorName.pid,
    };

    const PKEY_FRIENDLY_NAME: PROPERTYKEY = PROPERTYKEY {
        fmtid: GUID::from_u128(0xa45c254e_df1c_4efd_8020_67d146a850e0),
        pid: 14,
    };

    #[implement(IMMNotificationClient)]
    struct NotificationSink {
        on_event: NotifyCallback,
    }

    impl IMMNotificationClient_Impl for NotificationSink_Impl {
        fn OnDeviceStateChanged(
            &self,
            _pwstrdeviceid: &PCWSTR,
            _dwnewstate: DEVICE_STATE,
        ) -> windows_core::Result<()> {
            (self.on_event)(WinNotification::DevicesChanged);
            Ok(())
        }

        fn OnDeviceAdded(&self, _pwstrdeviceid: &PCWSTR) -> windows_core::Result<()> {
            (self.on_event)(WinNotification::DevicesChanged);
            Ok(())
        }

        fn OnDeviceRemoved(&self, _pwstrdeviceid: &PCWSTR) -> windows_core::Result<()> {
            (self.on_event)(WinNotification::DevicesChanged);
            Ok(())
        }

        fn OnDefaultDeviceChanged(
            &self,
            flow: EDataFlow,
            role: ERole,
            pwstrdefaultdeviceid: &PCWSTR,
        ) -> windows_core::Result<()> {
            if flow != eRender && flow != eCapture {
                return Ok(());
            }
            let mapped_role = if role == eConsole {
                Role::Console
            } else if role == eMultimedia {
                Role::Multimedia
            } else if role == eCommunications {
                Role::Communications
            } else {
                return Ok(());
            };

            let device_id = if pwstrdefaultdeviceid.is_null() {
                None
            } else {
                // SAFETY: `pwstrdefaultdeviceid` is a valid null-terminated UTF-16 string supplied by Windows.
                match unsafe { pwstrdefaultdeviceid.to_string() } {
                    Ok(s) if !s.is_empty() => Some(s),
                    Ok(_) => None,
                    Err(_) => return Ok(()),
                }
            };

            (self.on_event)(if flow == eRender {
                WinNotification::DefaultRenderChanged {
                    role: mapped_role,
                    device_id,
                }
            } else {
                WinNotification::DefaultCaptureChanged {
                    role: mapped_role,
                    device_id,
                }
            });
            Ok(())
        }

        fn OnPropertyValueChanged(
            &self,
            _pwstrdeviceid: &PCWSTR,
            key: &PROPERTYKEY,
        ) -> windows_core::Result<()> {
            if key.fmtid == PKEY_FRIENDLY_NAME.fmtid && key.pid == PKEY_FRIENDLY_NAME.pid {
                (self.on_event)(WinNotification::DevicesChanged);
            }
            Ok(())
        }
    }

    pub struct DeviceEnumeratorGuard {
        enumerator: IMMDeviceEnumerator,
        client: IMMNotificationClient,
    }

    impl DeviceEnumeratorGuard {
        pub fn register(on_event: NotifyCallback) -> anyhow::Result<Self> {
            // SAFETY: Called on the COM MTA service thread after `com::init_mta()`.
            let enumerator: IMMDeviceEnumerator =
                unsafe { CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL) }
                    .context("failed to instantiate MMDeviceEnumerator")?;
            let client: IMMNotificationClient = NotificationSink { on_event }.into();
            // SAFETY: `client` implements `IMMNotificationClient` and lives until `UnregisterEndpointNotificationCallback`.
            unsafe { enumerator.RegisterEndpointNotificationCallback(&client) }
                .context("failed to register IMMNotificationClient")?;
            Ok(Self { enumerator, client })
        }

        pub fn query_kind_properties(&self, device_id: &str) -> (Option<String>, Option<u32>) {
            let w_id = HSTRING::from(device_id);
            // SAFETY: `self.enumerator` is used on its COM MTA thread; `w_id` stays alive across the call.
            let Ok(dev) = (unsafe { self.enumerator.GetDevice(&w_id) }) else {
                return (None, None);
            };
            // SAFETY: `dev` is a valid `IMMDevice` on the MTA apartment.
            let Ok(store) = (unsafe { dev.OpenPropertyStore(STGM_READ) }) else {
                return (None, None);
            };
            let enumerator = read_string_prop(&store, &PKEY_ENUMERATOR_NAME);
            let form_factor = read_u32_prop(&store, &PKEY_AudioEndpoint_FormFactor);
            (enumerator, form_factor)
        }
    }

    impl Drop for DeviceEnumeratorGuard {
        fn drop(&mut self) {
            // SAFETY: Unregisters the callback previously registered on the same enumerator.
            unsafe {
                let _ = self
                    .enumerator
                    .UnregisterEndpointNotificationCallback(&self.client);
            }
        }
    }

    fn read_string_prop(store: &IPropertyStore, key: &PROPERTYKEY) -> Option<String> {
        let mut prop = unsafe { store.GetValue(key).ok()? };
        let res = if prop.vt() == VT_EMPTY {
            None
        } else {
            unsafe { PropVariantToStringAlloc(&prop) }
                .ok()
                .and_then(|pwstr| {
                    let s = if pwstr.is_null() {
                        None
                    } else {
                        unsafe { pwstr.to_string() }
                            .ok()
                            .filter(|v| !v.trim().is_empty())
                    };
                    unsafe { CoTaskMemFree(Some(pwstr.0 as *const _)) };
                    s
                })
        };
        unsafe {
            let _ = PropVariantClear(&mut prop);
        }
        res
    }

    fn read_u32_prop(store: &IPropertyStore, key: &PROPERTYKEY) -> Option<u32> {
        let mut prop = unsafe { store.GetValue(key).ok()? };
        let res = if prop.vt() == VT_EMPTY {
            None
        } else {
            unsafe { PropVariantToUInt32(&prop).ok() }
        };
        unsafe {
            let _ = PropVariantClear(&mut prop);
        }
        res
    }

    pub fn local_timestamp_string() -> String {
        // SAFETY: Win32 `GetLocalTime` returns an initialized `SYSTEMTIME` value.
        let st = unsafe { GetLocalTime() };
        format!(
            "{:04}-{:02}-{:02} {:02}:{:02}:{:02}.{:03}",
            st.wYear, st.wMonth, st.wDay, st.wHour, st.wMinute, st.wSecond, st.wMilliseconds
        )
    }
}

#[cfg(not(target_os = "windows"))]
mod imp {
    use std::io::{BufRead, BufReader};
    use std::process::{Child, Command, Stdio};
    use std::sync::{Arc, Mutex};
    use std::thread;
    use std::time::{SystemTime, UNIX_EPOCH};

    use ar_engine::devices::Role;
    use ar_engine::pactl;

    use super::{NotifyCallback, WinNotification};

    pub struct DeviceEnumeratorGuard {
        child: Arc<Mutex<Option<Child>>>,
    }

    impl DeviceEnumeratorGuard {
        pub fn register(on_event: NotifyCallback) -> anyhow::Result<Self> {
            let child_slot: Arc<Mutex<Option<Child>>> = Arc::new(Mutex::new(None));
            if let Ok(mut child) = Command::new("pactl")
                .env("LC_ALL", "C")
                .arg("subscribe")
                .stdin(Stdio::null())
                .stdout(Stdio::piped())
                .stderr(Stdio::null())
                .spawn()
            {
                let stdout = child.stdout.take();
                if let Ok(mut g) = child_slot.lock() {
                    *g = Some(child);
                }
                if let Some(out) = stdout {
                    let _ = thread::Builder::new()
                        .name("pactl-subscribe".into())
                        .spawn(move || {
                            let reader = BufReader::new(out);
                            for line in reader.lines().map_while(Result::ok) {
                                if line.contains("on sink") || line.contains("on source") {
                                    (on_event)(WinNotification::DevicesChanged);
                                } else if line.contains("on server") {
                                    let def_r = pactl::default_sink().ok().flatten();
                                    (on_event)(WinNotification::DefaultRenderChanged {
                                        role: Role::Multimedia,
                                        device_id: def_r,
                                    });
                                }
                            }
                        });
                }
            }
            Ok(Self { child: child_slot })
        }

        pub fn query_kind_properties(&self, device_id: &str) -> (Option<String>, Option<u32>) {
            let Ok(sinks) = pactl::list_sinks() else {
                return (None, None);
            };
            let Some(node) = sinks.into_iter().find(|n| n.name == device_id) else {
                return (None, None);
            };
            let enumerator = match node.bus.as_deref() {
                Some("bluetooth") => Some("BTHENUM".to_string()),
                Some("usb") => Some("USB".to_string()),
                Some("pci") => Some("HDAUDIO".to_string()),
                _ if node.name.starts_with("bluez_") => Some("BTHENUM".to_string()),
                _ => None,
            };
            let form_factor = match node.form_factor.as_deref() {
                Some("headphones") => Some(3),
                Some("headset") => Some(5),
                Some("speaker") | Some("internal") => Some(1),
                Some("handset") => Some(4),
                _ => None,
            };
            (enumerator, form_factor)
        }
    }

    impl Drop for DeviceEnumeratorGuard {
        fn drop(&mut self) {
            if let Ok(mut g) = self.child.lock()
                && let Some(mut c) = g.take()
            {
                let _ = c.kill();
                let _ = c.wait();
            }
        }
    }

    pub fn local_timestamp_string() -> String {
        let now = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default();
        let secs = now.as_secs() as i64;
        let ms = now.subsec_millis();
        // Howard Hinnant civil-from-days UTC conversion (zero external deps).
        let days = secs.div_euclid(86_400);
        let sod = secs.rem_euclid(86_400);
        let z = days + 719_468;
        let era = z.div_euclid(146_097);
        let doe = z - era * 146_097;
        let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
        let y = yoe + era * 400;
        let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
        let mp = (5 * doy + 2) / 153;
        let d = doy - (153 * mp + 2) / 5 + 1;
        let m = if mp < 10 { mp + 3 } else { mp - 9 };
        let y = y + i64::from(m <= 2);
        let hour = sod / 3600;
        let min = (sod % 3600) / 60;
        let sec = sod % 60;
        format!("{y:04}-{m:02}-{d:02} {hour:02}:{min:02}:{sec:02}.{ms:03}Z")
    }
}

pub use imp::{DeviceEnumeratorGuard, local_timestamp_string};

/// Polls `default_device_id` every 10 ms until `expected_id` matches or `timeout` elapses.
pub fn wait_for_default(
    dir: Dir,
    role: Role,
    expected_id: &str,
    timeout: Duration,
) -> anyhow::Result<bool> {
    let start = Instant::now();
    loop {
        if default_device_id(dir, role)?.as_deref() == Some(expected_id) {
            return Ok(true);
        }
        if start.elapsed() >= timeout {
            return Ok(false);
        }
        thread::sleep(Duration::from_millis(10));
    }
}
