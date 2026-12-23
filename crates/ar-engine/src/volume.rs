//! Endpoint volume control (`IAudioEndpointVolume` on Windows, `pactl` on Linux)
//! and global volume key simulation.

/// Hardware support flags returned by [`EndpointVolume::hardware_support`].
pub const HARDWARE_SUPPORT_VOLUME: u32 = 1;
pub const HARDWARE_SUPPORT_MUTE: u32 = 2;
pub const HARDWARE_SUPPORT_METER: u32 = 4;

/// System volume media keys.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum VolumeKey {
    Up,
    Down,
    Mute,
}

#[cfg(target_os = "windows")]
mod imp {
    use std::ptr;

    use anyhow::Context;
    use wasapi::Device;
    use windows::Win32::Media::Audio::Endpoints::IAudioEndpointVolume;
    use windows::Win32::System::Com::CLSCTX_ALL;
    use windows::Win32::UI::Input::KeyboardAndMouse::{
        INPUT, INPUT_0, INPUT_KEYBOARD, KEYBD_EVENT_FLAGS, KEYBDINPUT, KEYEVENTF_KEYUP, SendInput,
        VIRTUAL_KEY, VK_VOLUME_DOWN, VK_VOLUME_MUTE, VK_VOLUME_UP,
    };
    use windows_core::Error as WinError;

    use super::VolumeKey;

    /// Wrapper around Windows `IAudioEndpointVolume` for an audio endpoint.
    pub struct EndpointVolume {
        inner: IAudioEndpointVolume,
    }

    impl EndpointVolume {
        pub fn for_device(dev: &Device) -> anyhow::Result<Self> {
            // SAFETY: `dev.as_immdevice()` is a valid COM pointer on an initialized apartment.
            let inner: IAudioEndpointVolume =
                unsafe { dev.as_immdevice().Activate(CLSCTX_ALL, None) }
                    .context("failed to activate IAudioEndpointVolume")?;
            Ok(Self { inner })
        }

        pub fn scalar(&self) -> anyhow::Result<f32> {
            // SAFETY: `self.inner` is a valid `IAudioEndpointVolume`.
            Ok(unsafe { self.inner.GetMasterVolumeLevelScalar()? })
        }

        pub fn set_scalar(&self, v: f32) -> anyhow::Result<()> {
            if !v.is_finite() || !(0.0..=1.0).contains(&v) {
                anyhow::bail!("volume scalar {v} out of valid range 0.0..=1.0");
            }
            // SAFETY: `self.inner` is valid and `pguideventcontext` is null.
            unsafe { self.inner.SetMasterVolumeLevelScalar(v, ptr::null())? };
            Ok(())
        }

        pub fn db(&self) -> anyhow::Result<f32> {
            // SAFETY: `self.inner` is a valid `IAudioEndpointVolume`.
            Ok(unsafe { self.inner.GetMasterVolumeLevel()? })
        }

        pub fn mute(&self) -> anyhow::Result<bool> {
            // SAFETY: `self.inner` is a valid `IAudioEndpointVolume`.
            Ok(unsafe { self.inner.GetMute()? }.as_bool())
        }

        pub fn set_mute(&self, m: bool) -> anyhow::Result<()> {
            // SAFETY: `self.inner` is valid and `pguideventcontext` is null.
            unsafe { self.inner.SetMute(m, ptr::null())? };
            Ok(())
        }

        pub fn range_db(&self) -> anyhow::Result<(f32, f32, f32)> {
            let (mut min_db, mut max_db, mut step_db) = (0.0, 0.0, 0.0);
            // SAFETY: Pointers point to valid stack `f32` variables.
            unsafe {
                self.inner
                    .GetVolumeRange(&mut min_db, &mut max_db, &mut step_db)?
            };
            Ok((min_db, max_db, step_db))
        }

        pub fn hardware_support(&self) -> anyhow::Result<u32> {
            // SAFETY: `self.inner` is a valid `IAudioEndpointVolume`.
            Ok(unsafe { self.inner.QueryHardwareSupport()? })
        }
    }

    pub fn press_volume_key(k: VolumeKey) -> anyhow::Result<()> {
        let vk: VIRTUAL_KEY = match k {
            VolumeKey::Up => VK_VOLUME_UP,
            VolumeKey::Down => VK_VOLUME_DOWN,
            VolumeKey::Mute => VK_VOLUME_MUTE,
        };
        let make_input = |flags: KEYBD_EVENT_FLAGS| INPUT {
            r#type: INPUT_KEYBOARD,
            Anonymous: INPUT_0 {
                ki: KEYBDINPUT {
                    wVk: vk,
                    wScan: 0,
                    dwFlags: flags,
                    time: 0,
                    dwExtraInfo: 0,
                },
            },
        };
        let inputs = [
            make_input(KEYBD_EVENT_FLAGS(0)),
            make_input(KEYEVENTF_KEYUP),
        ];

        // SAFETY: `inputs` is a valid slice of two initialized `INPUT` structs.
        let sent = unsafe { SendInput(&inputs, std::mem::size_of::<INPUT>() as i32) };
        if sent != inputs.len() as u32 {
            return Err(WinError::from_thread()).context("SendInput failed to send volume key");
        }
        Ok(())
    }
}

#[cfg(not(target_os = "windows"))]
mod imp {
    use super::{HARDWARE_SUPPORT_MUTE, HARDWARE_SUPPORT_VOLUME, VolumeKey};
    use crate::devices::{Device, Dir};
    use crate::pactl;

    pub struct EndpointVolume {
        name: String,
        is_sink: bool,
    }

    impl EndpointVolume {
        pub fn for_device(dev: &Device) -> anyhow::Result<Self> {
            Ok(Self {
                name: dev.id.clone(),
                is_sink: dev.dir == Dir::Render,
            })
        }

        pub fn scalar(&self) -> anyhow::Result<f32> {
            Ok(pactl::get_volume_scalar(self.is_sink, &self.name)?.clamp(0.0, 1.0))
        }

        pub fn set_scalar(&self, v: f32) -> anyhow::Result<()> {
            if !v.is_finite() || !(0.0..=1.0).contains(&v) {
                anyhow::bail!("volume scalar {v} out of valid range 0.0..=1.0");
            }
            pactl::set_volume_scalar(self.is_sink, &self.name, v)
        }

        pub fn db(&self) -> anyhow::Result<f32> {
            pactl::get_volume_db(self.is_sink, &self.name)
        }

        pub fn mute(&self) -> anyhow::Result<bool> {
            pactl::get_mute(self.is_sink, &self.name)
        }

        pub fn set_mute(&self, m: bool) -> anyhow::Result<()> {
            pactl::set_mute(self.is_sink, &self.name, m)
        }

        pub fn range_db(&self) -> anyhow::Result<(f32, f32, f32)> {
            Ok((-96.0, 0.0, 1.0))
        }

        pub fn hardware_support(&self) -> anyhow::Result<u32> {
            Ok(HARDWARE_SUPPORT_VOLUME | HARDWARE_SUPPORT_MUTE)
        }
    }

    pub fn press_volume_key(k: VolumeKey) -> anyhow::Result<()> {
        match k {
            VolumeKey::Up => {
                let _ = pactl::run_pactl(&["set-sink-volume", "@DEFAULT_SINK@", "+5%"])?;
            }
            VolumeKey::Down => {
                let _ = pactl::run_pactl(&["set-sink-volume", "@DEFAULT_SINK@", "-5%"])?;
            }
            VolumeKey::Mute => {
                let _ = pactl::run_pactl(&["set-sink-mute", "@DEFAULT_SINK@", "toggle"])?;
            }
        }
        Ok(())
    }
}

pub use imp::{EndpointVolume, press_volume_key};
