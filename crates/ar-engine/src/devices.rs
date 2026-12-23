//! Audio device enumeration, querying, and default endpoint lookup.

use serde::{Deserialize, Serialize};
#[cfg(target_os = "windows")]
use wasapi::{Device, DeviceEnumerator, DeviceState, Direction, SampleType, WasapiError};
#[cfg(target_os = "windows")]
use windows::Win32::Foundation::ERROR_NOT_FOUND;
#[cfg(target_os = "windows")]
use windows::Win32::Media::Audio::{
    DEVICE_STATE, DEVICE_STATE_ACTIVE, DEVICE_STATE_DISABLED, DEVICE_STATE_NOTPRESENT,
    DEVICE_STATE_UNPLUGGED, EDataFlow, ERole, IMMDeviceEnumerator, MMDeviceEnumerator,
};
#[cfg(target_os = "windows")]
use windows::Win32::System::Com::{CLSCTX_ALL, CoCreateInstance};

#[cfg(target_os = "windows")]
use crate::com;

/// Audio endpoint direction.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Dir {
    Render,
    Capture,
}

#[cfg(target_os = "windows")]
impl From<Dir> for Direction {
    fn from(d: Dir) -> Self {
        match d {
            Dir::Render => Direction::Render,
            Dir::Capture => Direction::Capture,
        }
    }
}

#[cfg(target_os = "windows")]
impl From<Dir> for EDataFlow {
    fn from(d: Dir) -> Self {
        Direction::from(d).into()
    }
}

/// Audio endpoint role (Windows roles; Linux maps all roles to the default sink/source).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum Role {
    Console,
    Multimedia,
    Communications,
}

#[cfg(target_os = "windows")]
impl From<Role> for wasapi::Role {
    fn from(r: Role) -> Self {
        match r {
            Role::Console => wasapi::Role::Console,
            Role::Multimedia => wasapi::Role::Multimedia,
            Role::Communications => wasapi::Role::Communications,
        }
    }
}

#[cfg(target_os = "windows")]
impl From<Role> for ERole {
    fn from(r: Role) -> Self {
        wasapi::Role::from(r).into()
    }
}

/// Audio endpoint state.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum DevState {
    Active,
    Disabled,
    NotPresent,
    Unplugged,
}

#[cfg(target_os = "windows")]
impl From<DeviceState> for DevState {
    fn from(s: DeviceState) -> Self {
        match s {
            DeviceState::Active => DevState::Active,
            DeviceState::Disabled => DevState::Disabled,
            DeviceState::NotPresent => DevState::NotPresent,
            DeviceState::Unplugged => DevState::Unplugged,
        }
    }
}

/// Shared-mode audio mix format summary.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct MixFormat {
    pub sample_rate: u32,
    pub channels: u16,
    pub bits: u16,
    pub float: bool,
}

/// Summary information for an audio endpoint device.
#[derive(Debug, Clone)]
pub struct DeviceInfo {
    pub id: String,
    pub name: String,
    pub dir: Dir,
    pub state: DevState,
    pub mix_format: Option<MixFormat>,
    pub default_period_ms: Option<f64>,
    pub min_period_ms: Option<f64>,
}

/// Lists audio endpoints for the given direction.
#[cfg(target_os = "windows")]
pub fn list_devices(dir: Dir, include_inactive: bool) -> anyhow::Result<Vec<DeviceInfo>> {
    com::init_mta()?;
    to_infos(dir, enumerate_wasapi_devices(dir, include_inactive)?)
}

/// Lists active and disabled endpoints for the given direction (skips unplugged and
/// not-present ones, such as Bluetooth devices that were removed long ago).
#[cfg(target_os = "windows")]
pub fn list_present_devices(dir: Dir) -> anyhow::Result<Vec<DeviceInfo>> {
    com::init_mta()?;
    let mask = DEVICE_STATE(DEVICE_STATE_ACTIVE.0 | DEVICE_STATE_DISABLED.0);
    to_infos(dir, enumerate_with_mask(dir, mask)?)
}

#[cfg(target_os = "windows")]
fn to_infos(dir: Dir, raw_devices: Vec<Device>) -> anyhow::Result<Vec<DeviceInfo>> {
    let mut infos = Vec::with_capacity(raw_devices.len());

    for dev in raw_devices {
        let id = dev.get_id()?;
        let name = dev
            .get_friendlyname()
            .or_else(|_| dev.get_description())
            .unwrap_or_else(|_| id.clone());
        let state = DevState::from(dev.get_state()?);

        let (mix_format, default_period_ms, min_period_ms) = if state == DevState::Active {
            query_client_info(&dev)
        } else {
            (None, None, None)
        };

        infos.push(DeviceInfo {
            id,
            name,
            dir,
            state,
            mix_format,
            default_period_ms,
            min_period_ms,
        });
    }

    Ok(infos)
}

#[cfg(target_os = "windows")]
fn query_client_info(dev: &Device) -> (Option<MixFormat>, Option<f64>, Option<f64>) {
    let Ok(client) = dev.get_iaudioclient() else {
        return (None, None, None);
    };
    let mix_format = client.get_mixformat().ok().map(|wf| MixFormat {
        sample_rate: wf.get_samplespersec(),
        channels: wf.get_nchannels(),
        bits: wf.get_bitspersample(),
        float: matches!(wf.get_subformat(), Ok(SampleType::Float)),
    });
    let (def_ms, min_ms) = match client.get_device_period() {
        Ok((def_hns, min_hns)) => (
            Some(def_hns as f64 / 10_000.0),
            Some(min_hns as f64 / 10_000.0),
        ),
        Err(_) => (None, None),
    };
    (mix_format, def_ms, min_ms)
}

#[cfg(target_os = "windows")]
fn enumerate_wasapi_devices(dir: Dir, include_inactive: bool) -> anyhow::Result<Vec<Device>> {
    if !include_inactive {
        let enumerator = DeviceEnumerator::new()?;
        let collection = enumerator.get_device_collection(dir.into())?;
        let mut out = Vec::new();
        for item in &collection {
            out.push(item?);
        }
        return Ok(out);
    }

    let state_mask = DEVICE_STATE(
        DEVICE_STATE_ACTIVE.0
            | DEVICE_STATE_DISABLED.0
            | DEVICE_STATE_NOTPRESENT.0
            | DEVICE_STATE_UNPLUGGED.0,
    );
    enumerate_with_mask(dir, state_mask)
}

#[cfg(target_os = "windows")]
fn enumerate_with_mask(dir: Dir, state_mask: DEVICE_STATE) -> anyhow::Result<Vec<Device>> {
    // SAFETY: COM is initialized as MTA via `com::init_mta()`, and all COM interfaces are used on this apartment.
    unsafe {
        let enumerator: IMMDeviceEnumerator =
            CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL)?;
        let collection = enumerator.EnumAudioEndpoints(dir.into(), state_mask)?;
        let count = collection.GetCount()?;
        let mut out = Vec::with_capacity(count as usize);
        let wasapi_dir: Direction = dir.into();
        for i in 0..count {
            let imm = collection.Item(i)?;
            // `imm` came from `EnumAudioEndpoints(dir, ...)`, so its direction matches `wasapi_dir`.
            out.push(Device::from_raw(imm, wasapi_dir));
        }
        Ok(out)
    }
}

/// Selects a candidate index from `(id, friendly_name)` pairs using deterministic matching rules:
/// 1. Exact ID match.
/// 2. Exactly one case-insensitive exact name match.
/// 3. Exactly one case-insensitive substring match.
pub fn select(query: &str, candidates: &[(String, String)]) -> Result<usize, String> {
    if let Some(idx) = candidates.iter().position(|(id, _)| id == query) {
        return Ok(idx);
    }

    let available = || -> String {
        if candidates.is_empty() {
            "(none)".to_string()
        } else {
            candidates
                .iter()
                .map(|(_, name)| name.as_str())
                .collect::<Vec<_>>()
                .join(", ")
        }
    };

    if query.is_empty() {
        return Err(format!(
            "no match for empty device query; available: {}",
            available()
        ));
    }

    let q_lower = query.to_lowercase();

    let exact_matches: Vec<usize> = candidates
        .iter()
        .enumerate()
        .filter_map(|(i, (_, name))| (name.to_lowercase() == q_lower).then_some(i))
        .collect();
    if exact_matches.len() == 1 {
        return Ok(exact_matches[0]);
    }
    if exact_matches.len() > 1 {
        let matched = exact_matches
            .iter()
            .map(|&i| candidates[i].1.as_str())
            .collect::<Vec<_>>()
            .join(", ");
        return Err(format!(
            "ambiguous device query {:?}; matches: {}",
            query, matched
        ));
    }

    let substr_matches: Vec<usize> = candidates
        .iter()
        .enumerate()
        .filter_map(|(i, (_, name))| name.to_lowercase().contains(&q_lower).then_some(i))
        .collect();
    if substr_matches.len() == 1 {
        return Ok(substr_matches[0]);
    }
    if substr_matches.len() > 1 {
        let matched = substr_matches
            .iter()
            .map(|&i| candidates[i].1.as_str())
            .collect::<Vec<_>>()
            .join(", ");
        return Err(format!(
            "ambiguous device query {:?}; matches: {}",
            query, matched
        ));
    }

    Err(format!(
        "no match for device query {:?}; available: {}",
        query,
        available()
    ))
}

/// Finds an active audio endpoint matching `query` via [`select`].
#[cfg(target_os = "windows")]
pub fn find_device(dir: Dir, query: &str) -> anyhow::Result<Device> {
    com::init_mta()?;
    let enumerator = DeviceEnumerator::new()?;
    let collection = enumerator.get_device_collection(dir.into())?;

    let mut devices = Vec::new();
    let mut candidates = Vec::new();
    for item in &collection {
        let dev = item?;
        let id = dev.get_id()?;
        let name = dev.get_friendlyname().unwrap_or_else(|_| id.clone());
        candidates.push((id, name));
        devices.push(dev);
    }

    let idx = select(query, &candidates).map_err(|msg| anyhow::anyhow!("{msg}"))?;
    Ok(devices.swap_remove(idx))
}

/// Returns the current state of the endpoint with `device_id` (works for disabled endpoints too).
#[cfg(target_os = "windows")]
pub fn device_state(device_id: &str) -> anyhow::Result<DevState> {
    com::init_mta()?;
    let enumerator = DeviceEnumerator::new()?;
    let dev = enumerator.get_device(device_id)?;
    Ok(DevState::from(dev.get_state()?))
}

/// Polls [`device_state`] every 10 ms until it equals `want` or `timeout` passes.
/// Returns the elapsed time on success, `None` on timeout.
pub fn wait_for_state(
    device_id: &str,
    want: DevState,
    timeout: std::time::Duration,
) -> anyhow::Result<Option<std::time::Duration>> {
    let start = std::time::Instant::now();
    loop {
        if device_state(device_id)? == want {
            return Ok(Some(start.elapsed()));
        }
        if start.elapsed() >= timeout {
            return Ok(None);
        }
        std::thread::sleep(std::time::Duration::from_millis(10));
    }
}

/// Returns the device ID of the default endpoint for `(dir, role)`, or `None` if no default exists.
#[cfg(target_os = "windows")]
pub fn default_device_id(dir: Dir, role: Role) -> anyhow::Result<Option<String>> {
    com::init_mta()?;
    let enumerator = DeviceEnumerator::new()?;
    match enumerator.get_default_device_for_role(dir.into(), role.into()) {
        Ok(dev) => Ok(Some(dev.get_id()?)),
        Err(WasapiError::Windows(err)) if err.code() == ERROR_NOT_FOUND.to_hresult() => Ok(None),
        Err(err) => Err(err.into()),
    }
}

#[cfg(not(target_os = "windows"))]
mod linux {
    use super::*;
    use crate::pactl;

    #[derive(Debug, Clone)]
    pub struct Device {
        pub id: String,
        pub name: String,
        pub dir: Dir,
    }

    impl Device {
        pub fn get_id(&self) -> anyhow::Result<String> {
            Ok(self.id.clone())
        }

        pub fn get_friendlyname(&self) -> anyhow::Result<String> {
            Ok(self.name.clone())
        }
    }

    fn nodes_for(dir: Dir) -> anyhow::Result<Vec<pactl::PaNode>> {
        match dir {
            Dir::Render => pactl::list_sinks(),
            Dir::Capture => pactl::list_sources(),
        }
    }

    pub fn list_devices(dir: Dir, _include_inactive: bool) -> anyhow::Result<Vec<DeviceInfo>> {
        let nodes = nodes_for(dir)?;
        Ok(nodes
            .into_iter()
            .map(|n| DeviceInfo {
                id: n.name,
                name: n.description,
                dir,
                state: DevState::Active,
                mix_format: Some(MixFormat {
                    sample_rate: 48_000,
                    channels: 2,
                    bits: 32,
                    float: true,
                }),
                default_period_ms: Some(10.0),
                min_period_ms: Some(5.0),
            })
            .collect())
    }

    pub fn list_present_devices(dir: Dir) -> anyhow::Result<Vec<DeviceInfo>> {
        list_devices(dir, true)
    }

    pub fn find_device(dir: Dir, query: &str) -> anyhow::Result<Device> {
        let nodes = nodes_for(dir)?;
        let candidates: Vec<(String, String)> = nodes
            .iter()
            .map(|n| (n.name.clone(), n.description.clone()))
            .collect();
        let idx = select(query, &candidates).map_err(|msg| anyhow::anyhow!("{msg}"))?;
        let n = &nodes[idx];
        Ok(Device {
            id: n.name.clone(),
            name: n.description.clone(),
            dir,
        })
    }

    pub fn get_device(dir: Dir, id: &str) -> anyhow::Result<Device> {
        if let Ok(nodes) = nodes_for(dir)
            && let Some(n) = nodes.into_iter().find(|n| n.name == id)
        {
            return Ok(Device {
                id: n.name,
                name: n.description,
                dir,
            });
        }
        Ok(Device {
            id: id.to_string(),
            name: id.to_string(),
            dir,
        })
    }

    pub fn device_state(device_id: &str) -> anyhow::Result<DevState> {
        if let Ok(sinks) = pactl::list_sinks()
            && sinks.iter().any(|s| s.name == device_id)
        {
            return Ok(DevState::Active);
        }
        if let Ok(sources) = pactl::list_sources()
            && sources.iter().any(|s| s.name == device_id)
        {
            return Ok(DevState::Active);
        }
        Ok(DevState::NotPresent)
    }

    pub fn default_device_id(dir: Dir, _role: Role) -> anyhow::Result<Option<String>> {
        match dir {
            Dir::Render => pactl::default_sink(),
            Dir::Capture => pactl::default_source(),
        }
    }
}

#[cfg(not(target_os = "windows"))]
pub use linux::{
    Device, default_device_id, device_state, find_device, get_device, list_devices,
    list_present_devices,
};

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_candidates() -> Vec<(String, String)> {
        vec![
            (
                "{0.0.0.00000000}.{1111}".to_string(),
                "CABLE Input (VB-Audio Virtual Cable)".to_string(),
            ),
            (
                "{0.0.0.00000000}.{2222}".to_string(),
                "CABLE In 16ch (VB-Audio Virtual Cable)".to_string(),
            ),
            (
                "{0.0.0.00000000}.{3333}".to_string(),
                "Speakers (Realtek High Definition Audio)".to_string(),
            ),
        ]
    }

    #[test]
    fn select_exact_id() {
        let c = sample_candidates();
        assert_eq!(select("{0.0.0.00000000}.{2222}", &c), Ok(1));
    }

    #[test]
    fn select_exact_name() {
        let c = sample_candidates();
        assert_eq!(select("CABLE Input (VB-Audio Virtual Cable)", &c), Ok(0));
    }

    #[test]
    fn select_unique_substring() {
        let c = sample_candidates();
        assert_eq!(select("CABLE Input", &c), Ok(0));
        assert_eq!(select("Realtek", &c), Ok(2));
    }

    #[test]
    fn select_ambiguous_cable_in() {
        let c = sample_candidates();
        let err = select("CABLE In", &c).unwrap_err();
        assert!(err.contains("ambiguous"), "unexpected error: {err}");
        assert!(err.contains("CABLE Input"));
        assert!(err.contains("CABLE In 16ch"));
    }

    #[test]
    fn select_no_match_lists_available() {
        let c = sample_candidates();
        let err = select("HDMI", &c).unwrap_err();
        assert!(err.contains("no match"), "unexpected error: {err}");
        assert!(err.contains("CABLE Input (VB-Audio Virtual Cable)"));
        assert!(err.contains("Speakers (Realtek High Definition Audio)"));
    }

    #[test]
    fn select_case_insensitive() {
        let c = sample_candidates();
        assert_eq!(select("cable input (vb-audio virtual cable)", &c), Ok(0));
        assert_eq!(select("speakers", &c), Ok(2));
    }
}
