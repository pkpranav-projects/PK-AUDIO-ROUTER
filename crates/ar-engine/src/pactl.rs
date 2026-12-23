//! PulseAudio / PipeWire (`pipewire-pulse`) CLI helpers used by the Linux audio backend.

use std::process::{Command, Stdio};
use std::sync::Mutex;

use anyhow::Context;

/// Default virtual sink name created while Listen Together is active on Linux.
pub const VIRTUAL_SINK_NAME: &str = "pk_audio_router_cable";
/// Default monitor source name paired with [`VIRTUAL_SINK_NAME`].
pub const VIRTUAL_SOURCE_NAME: &str = "pk_audio_router_cable.monitor";

static LOADED_MODULE_ID: Mutex<Option<String>> = Mutex::new(None);

#[derive(Debug, Clone)]
pub struct PaNode {
    pub name: String,
    pub description: String,
    pub state: String,
    pub sample_rate: u32,
    pub channels: u16,
    pub bus: Option<String>,
    pub form_factor: Option<String>,
}

/// Runs `pactl` with `LC_ALL=C` and returns stdout trimmed.
pub fn run_pactl(args: &[&str]) -> anyhow::Result<String> {
    let out = Command::new("pactl")
        .env("LC_ALL", "C")
        .args(args)
        .stdin(Stdio::null())
        .output()
        .with_context(|| format!("failed to execute pactl {:?}", args))?;
    if !out.status.success() {
        let stderr = String::from_utf8_lossy(&out.stderr);
        anyhow::bail!("pactl {:?} failed: {}", args, stderr.trim());
    }
    Ok(String::from_utf8_lossy(&out.stdout).trim().to_string())
}

/// Returns `true` when `pactl` can reach a running PipeWire (`pipewire-pulse`) or PulseAudio server.
pub fn is_available() -> bool {
    run_pactl(&["info"]).is_ok()
}

pub fn list_sinks() -> anyhow::Result<Vec<PaNode>> {
    list_nodes("sinks")
}

pub fn list_sources() -> anyhow::Result<Vec<PaNode>> {
    list_nodes("sources")
}

fn list_nodes(kind: &str) -> anyhow::Result<Vec<PaNode>> {
    if let Ok(json_text) = run_pactl(&["--format=json", "list", kind])
        && let Ok(nodes) = parse_nodes_json(&json_text)
    {
        return Ok(nodes);
    }
    let short = run_pactl(&["list", "short", kind])?;
    Ok(parse_nodes_short(&short))
}

fn parse_nodes_json(raw: &str) -> anyhow::Result<Vec<PaNode>> {
    let arr: Vec<serde_json::Value> = serde_json::from_str(raw)?;
    let mut out = Vec::with_capacity(arr.len());
    for item in arr {
        let Some(name) = item.get("name").and_then(|v| v.as_str()) else {
            continue;
        };
        let description = item
            .get("description")
            .and_then(|v| v.as_str())
            .filter(|s| !s.trim().is_empty())
            .unwrap_or(name)
            .to_string();
        let state = item
            .get("state")
            .and_then(|v| v.as_str())
            .unwrap_or("RUNNING")
            .to_string();
        let spec = item
            .get("sample_specification")
            .and_then(|v| v.as_str())
            .unwrap_or("");
        let (sample_rate, channels) = parse_sample_spec(spec);
        let props = item.get("properties");
        let bus = props
            .and_then(|p| p.get("device.bus"))
            .and_then(|v| v.as_str())
            .map(str::to_string);
        let form_factor = props
            .and_then(|p| p.get("device.form_factor"))
            .and_then(|v| v.as_str())
            .map(str::to_string);
        out.push(PaNode {
            name: name.to_string(),
            description,
            state,
            sample_rate,
            channels,
            bus,
            form_factor,
        });
    }
    Ok(out)
}

fn parse_nodes_short(raw: &str) -> Vec<PaNode> {
    raw.lines()
        .filter_map(|line| {
            let mut cols = line.split('\t');
            let _idx = cols.next()?;
            let name = cols.next()?.trim();
            if name.is_empty() {
                return None;
            }
            let _driver = cols.next();
            let spec = cols.next().unwrap_or("");
            let state = cols.next().unwrap_or("RUNNING").trim().to_string();
            let (sample_rate, channels) = parse_sample_spec(spec);
            Some(PaNode {
                name: name.to_string(),
                description: name.to_string(),
                state,
                sample_rate,
                channels,
                bus: None,
                form_factor: None,
            })
        })
        .collect()
}

fn parse_sample_spec(spec: &str) -> (u32, u16) {
    let mut sr = 48_000u32;
    let mut ch = 2u16;
    for tok in spec.split_whitespace() {
        if let Some(ch_s) = tok.strip_suffix("ch")
            && let Ok(parsed) = ch_s.parse::<u16>()
            && parsed > 0
        {
            ch = parsed;
        } else if let Some(hz_s) = tok.strip_suffix("Hz")
            && let Ok(parsed) = hz_s.parse::<u32>()
            && parsed > 0
        {
            sr = parsed;
        }
    }
    (sr, ch)
}

pub fn default_sink() -> anyhow::Result<Option<String>> {
    match run_pactl(&["get-default-sink"]) {
        Ok(s) if !s.is_empty() && s != "@DEFAULT_SINK@" => Ok(Some(s)),
        Ok(_) => Ok(None),
        Err(_) => Ok(None),
    }
}

pub fn default_source() -> anyhow::Result<Option<String>> {
    match run_pactl(&["get-default-source"]) {
        Ok(s) if !s.is_empty() && s != "@DEFAULT_SOURCE@" => Ok(Some(s)),
        Ok(_) => Ok(None),
        Err(_) => Ok(None),
    }
}

pub fn set_default_sink(name: &str) -> anyhow::Result<()> {
    let _ = run_pactl(&["set-default-sink", name])?;
    Ok(())
}

pub fn set_default_source(name: &str) -> anyhow::Result<()> {
    let _ = run_pactl(&["set-default-source", name])?;
    Ok(())
}

pub fn get_volume_scalar(is_sink: bool, name: &str) -> anyhow::Result<f32> {
    let cmd = if is_sink {
        "get-sink-volume"
    } else {
        "get-source-volume"
    };
    let out = run_pactl(&[cmd, name])?;
    parse_volume_scalar(&out).context("could not parse pactl volume percentage")
}

pub fn set_volume_scalar(is_sink: bool, name: &str, v: f32) -> anyhow::Result<()> {
    let cmd = if is_sink {
        "set-sink-volume"
    } else {
        "set-source-volume"
    };
    let pct = format!("{}%", (v.clamp(0.0, 1.0) * 100.0).round() as u32);
    let _ = run_pactl(&[cmd, name, &pct])?;
    Ok(())
}

pub fn get_volume_db(is_sink: bool, name: &str) -> anyhow::Result<f32> {
    let cmd = if is_sink {
        "get-sink-volume"
    } else {
        "get-source-volume"
    };
    let out = run_pactl(&[cmd, name])?;
    Ok(parse_volume_db(&out).unwrap_or(0.0))
}

pub fn get_mute(is_sink: bool, name: &str) -> anyhow::Result<bool> {
    let cmd = if is_sink {
        "get-sink-mute"
    } else {
        "get-source-mute"
    };
    let out = run_pactl(&[cmd, name])?;
    Ok(out.to_ascii_lowercase().contains("yes"))
}

pub fn set_mute(is_sink: bool, name: &str, muted: bool) -> anyhow::Result<()> {
    let cmd = if is_sink {
        "set-sink-mute"
    } else {
        "set-source-mute"
    };
    let val = if muted { "1" } else { "0" };
    let _ = run_pactl(&[cmd, name, val])?;
    Ok(())
}

fn parse_volume_scalar(raw: &str) -> Option<f32> {
    for tok in raw.split_whitespace() {
        if let Some(num) = tok.strip_suffix('%')
            && let Ok(pct) = num.parse::<f32>()
        {
            return Some((pct / 100.0).clamp(0.0, 1.5));
        }
    }
    None
}

fn parse_volume_db(raw: &str) -> Option<f32> {
    let tokens: Vec<&str> = raw.split_whitespace().collect();
    for pair in tokens.windows(2) {
        if pair[1] == "dB" {
            if pair[0] == "-inf" {
                return Some(-96.0);
            }
            if let Ok(db) = pair[0].parse::<f32>() {
                return Some(db);
            }
        }
    }
    None
}

/// Ensures a temporary PipeWire/PulseAudio null sink exists for routing capture.
pub fn ensure_null_sink(sink_name: &str, description: &str) -> anyhow::Result<()> {
    if list_sinks()?.iter().any(|s| s.name == sink_name) {
        return Ok(());
    }
    let sink_arg = format!("sink_name={sink_name}");
    let desc_safe = description.replace(' ', "_");
    let props_arg = format!("sink_properties=device.description={desc_safe}");
    let mod_id = run_pactl(&["load-module", "module-null-sink", &sink_arg, &props_arg])?;
    if let Ok(mut guard) = LOADED_MODULE_ID.lock() {
        *guard = Some(mod_id);
    }
    Ok(())
}

/// Unloads the temporary null sink module created by [`ensure_null_sink`] (or found by name).
pub fn remove_null_sink(sink_name: &str) -> anyhow::Result<()> {
    let saved = LOADED_MODULE_ID.lock().ok().and_then(|mut g| g.take());
    if let Some(id) = saved {
        let _ = run_pactl(&["unload-module", &id]);
        return Ok(());
    }
    let needle = format!("sink_name={sink_name}");
    if let Ok(mods) = run_pactl(&["list", "short", "modules"]) {
        for line in mods.lines() {
            if line.contains(&needle)
                && let Some(id) = line.split('\t').next()
                && !id.trim().is_empty()
            {
                let _ = run_pactl(&["unload-module", id.trim()]);
            }
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_sample_spec_rate_and_channels() {
        assert_eq!(parse_sample_spec("float32le 2ch 48000Hz"), (48_000, 2));
        assert_eq!(parse_sample_spec("s16le 1ch 44100Hz"), (44_100, 1));
    }

    #[test]
    fn parses_pactl_volume_output() {
        let raw = "Volume: front-left: 42598 /  65% / -11.22 dB,   front-right: 42598 /  65% / -11.22 dB";
        assert!((parse_volume_scalar(raw).unwrap() - 0.65).abs() < 1e-4);
        assert!((parse_volume_db(raw).unwrap() - (-11.22)).abs() < 1e-2);
    }

    #[test]
    fn parses_nodes_json_array() {
        let sample = r#"[
            {"name":"bluez_output.AA_BB","description":"Sony WH-CH720N","state":"RUNNING","sample_specification":"s16le 2ch 48000Hz","properties":{"device.bus":"bluetooth","device.form_factor":"headset"}}
        ]"#;
        let nodes = parse_nodes_json(sample).unwrap();
        assert_eq!(nodes.len(), 1);
        assert_eq!(nodes[0].name, "bluez_output.AA_BB");
        assert_eq!(nodes[0].description, "Sony WH-CH720N");
        assert_eq!(nodes[0].bus.as_deref(), Some("bluetooth"));
        assert_eq!(nodes[0].form_factor.as_deref(), Some("headset"));
    }
}
