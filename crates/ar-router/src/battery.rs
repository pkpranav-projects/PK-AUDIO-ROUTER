//! Battery level of audio output devices (for example Bluetooth headphones).
//!
//! On Windows, reads `DEVPKEY_Bluetooth_BatteryLevel` via SetupAPI/CfgMgr32 container IDs.
//! On Linux, queries `upower` for BlueZ Bluetooth headset battery percentages.

#[cfg(target_os = "windows")]
mod imp {
    use windows::Win32::Devices::DeviceAndDriverInstallation::{
        CM_GETIDLIST_FILTER_PRESENT, CM_Get_DevNode_PropertyW, CM_Get_Device_ID_List_SizeW,
        CM_Get_Device_ID_ListW, CM_LOCATE_DEVNODE_NORMAL, CM_Locate_DevNodeW, CR_SUCCESS,
    };
    use windows::Win32::Devices::Properties::{
        DEVPKEY_Device_ContainerId, DEVPROP_TYPE_BYTE, DEVPROP_TYPE_GUID, DEVPROPTYPE,
    };
    use windows::Win32::Foundation::DEVPROPKEY;
    use windows_core::{GUID, HSTRING, PCWSTR};

    const DEVPKEY_BLUETOOTH_BATTERY_LEVEL: DEVPROPKEY = DEVPROPKEY {
        fmtid: GUID::from_u128(0x104ea319_6ee2_4701_bd47_8ddbf425bbe5),
        pid: 2,
    };

    const NULL_CONTAINER: GUID = GUID::from_u128(0x00000000_0000_0000_ffff_ffffffffffff);

    pub(crate) fn endpoint_instance_id(endpoint_id: &str) -> String {
        format!("SWD\\MMDEVAPI\\{endpoint_id}")
    }

    fn locate(instance_id: &str) -> Option<u32> {
        let w = HSTRING::from(instance_id);
        let mut devinst = 0u32;
        // SAFETY: `w` outlives the call and `devinst` is a valid out pointer.
        let cr =
            unsafe { CM_Locate_DevNodeW(&mut devinst, PCWSTR(w.as_ptr()), CM_LOCATE_DEVNODE_NORMAL) };
        (cr == CR_SUCCESS).then_some(devinst)
    }

    fn read_prop(devinst: u32, key: &DEVPROPKEY, buf: &mut [u8]) -> Option<(DEVPROPTYPE, usize)> {
        let mut ty = DEVPROPTYPE(0);
        let mut size = buf.len() as u32;
        // SAFETY: `buf` is valid for `size` bytes; out pointers are valid locals.
        let cr = unsafe {
            CM_Get_DevNode_PropertyW(devinst, key, &mut ty, Some(buf.as_mut_ptr()), &mut size, 0)
        };
        (cr == CR_SUCCESS).then_some((ty, size as usize))
    }

    fn container_of(devinst: u32) -> Option<GUID> {
        let mut buf = [0u8; 16];
        match read_prop(devinst, &DEVPKEY_Device_ContainerId, &mut buf)? {
            (ty, 16) if ty == DEVPROP_TYPE_GUID => {
                let d1 = u32::from_le_bytes([buf[0], buf[1], buf[2], buf[3]]);
                let d2 = u16::from_le_bytes([buf[4], buf[5]]);
                let d3 = u16::from_le_bytes([buf[6], buf[7]]);
                let mut d4 = [0u8; 8];
                d4.copy_from_slice(&buf[8..16]);
                Some(GUID::from_values(d1, d2, d3, d4))
            }
            _ => None,
        }
    }

    fn battery_of(devinst: u32) -> Option<u8> {
        let mut buf = [0u8; 1];
        match read_prop(devinst, &DEVPKEY_BLUETOOTH_BATTERY_LEVEL, &mut buf)? {
            (ty, 1) if ty == DEVPROP_TYPE_BYTE && buf[0] <= 100 => Some(buf[0]),
            _ => None,
        }
    }

    fn present_instance_ids() -> Vec<String> {
        let mut len = 0u32;
        // SAFETY: `len` is a valid out pointer; a null filter is allowed.
        if unsafe { CM_Get_Device_ID_List_SizeW(&mut len, PCWSTR::null(), CM_GETIDLIST_FILTER_PRESENT) }
            != CR_SUCCESS
            || len == 0
        {
            return Vec::new();
        }
        let mut buf = vec![0u16; len as usize];
        // SAFETY: `buf` holds `len` u16 elements.
        if unsafe {
            CM_Get_Device_ID_ListW(PCWSTR::null(), &mut buf, CM_GETIDLIST_FILTER_PRESENT)
        } != CR_SUCCESS
        {
            return Vec::new();
        }
        super::split_multi_sz(&buf)
    }

    pub fn find_battery_node(endpoint_id: &str) -> Option<String> {
        let ep = locate(&endpoint_instance_id(endpoint_id))?;
        let container = container_of(ep)?;
        if container == GUID::zeroed() || container == NULL_CONTAINER {
            return None;
        }
        for id in present_instance_ids() {
            let Some(devinst) = locate(&id) else {
                continue;
            };
            if container_of(devinst) == Some(container) && battery_of(devinst).is_some() {
                return Some(id);
            }
        }
        None
    }

    pub fn read_battery(node_instance_id: &str) -> Option<u8> {
        battery_of(locate(node_instance_id)?)
    }
}

#[cfg(not(target_os = "windows"))]
mod imp {
    use std::process::Command;

    fn extract_bt_mac(endpoint_id: &str) -> Option<String> {
        let lower = endpoint_id.to_ascii_lowercase();
        let after = lower.strip_prefix("bluez_output.")?;
        let mac_part = after.split('.').next()?;
        let parts: Vec<&str> = mac_part.split('_').collect();
        if parts.len() == 6
            && parts
                .iter()
                .all(|p| p.len() == 2 && p.bytes().all(|b| b.is_ascii_hexdigit()))
        {
            Some(parts.join("_"))
        } else {
            None
        }
    }

    pub fn find_battery_node(endpoint_id: &str) -> Option<String> {
        let mac = extract_bt_mac(endpoint_id)?;
        let out = Command::new("upower").arg("-e").output().ok()?;
        if !out.status.success() {
            return None;
        }
        let text = String::from_utf8_lossy(&out.stdout);
        let needle = mac.to_ascii_uppercase();
        text.lines()
            .find(|line| line.to_ascii_uppercase().contains(&needle))
            .map(|s| s.trim().to_string())
    }

    pub fn read_battery(node_instance_id: &str) -> Option<u8> {
        let out = Command::new("upower")
            .args(["-i", node_instance_id])
            .output()
            .ok()?;
        if !out.status.success() {
            return None;
        }
        let text = String::from_utf8_lossy(&out.stdout);
        for line in text.lines() {
            let trimmed = line.trim();
            if let Some(rest) = trimmed.strip_prefix("percentage:")
                && let Some(pct_str) = rest.trim().strip_suffix('%')
                && let Ok(pct) = pct_str.trim().parse::<u8>()
                && pct <= 100
            {
                return Some(pct);
            }
        }
        None
    }
}

pub use imp::{find_battery_node, read_battery};

#[cfg(any(target_os = "windows", test))]
fn split_multi_sz(buf: &[u16]) -> Vec<String> {
    buf.split(|&c| c == 0)
        .filter(|s| !s.is_empty())
        .map(String::from_utf16_lossy)
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn multi_sz_split() {
        let raw: Vec<u16> = "A\0BB\0\0".encode_utf16().collect();
        assert_eq!(split_multi_sz(&raw), vec!["A", "BB"]);
    }

    #[cfg(target_os = "windows")]
    #[test]
    fn endpoint_id_maps_to_swd_instance() {
        assert_eq!(
            imp::endpoint_instance_id("{0.0.0.00000000}.{abc}"),
            "SWD\\MMDEVAPI\\{0.0.0.00000000}.{abc}"
        );
    }

    #[test]
    #[ignore = "reads real devices on this machine"]
    fn probe_real() {
        for dev in ar_engine::devices::list_devices(ar_engine::devices::Dir::Render, false).unwrap()
        {
            let node = find_battery_node(&dev.id);
            let pct = node.as_deref().and_then(read_battery);
            println!("{} | node={node:?} | battery={pct:?}", dev.name);
        }
    }
}
