//! Small app-level settings stored next to the router config (`app-settings.json`).

use std::fs;
use std::path::Path;

use serde::{Deserialize, Serialize};

const FILE_NAME: &str = "app-settings.json";

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AppSettings {
    /// Register Ctrl+Alt+D as a global hotkey. Off by default (opt-in).
    #[serde(default)]
    pub hotkey_enabled: bool,
}

impl Default for AppSettings {
    fn default() -> Self {
        Self {
            hotkey_enabled: false,
        }
    }
}

pub fn load(config_dir: &Path) -> AppSettings {
    fs::read_to_string(config_dir.join(FILE_NAME))
        .ok()
        .and_then(|text| serde_json::from_str(&text).ok())
        .unwrap_or_default()
}

pub fn save(config_dir: &Path, settings: &AppSettings) -> std::io::Result<()> {
    fs::create_dir_all(config_dir)?;
    let json = serde_json::to_string_pretty(settings).map_err(std::io::Error::other)?;
    fs::write(config_dir.join(FILE_NAME), json)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn default_is_off() {
        assert!(!AppSettings::default().hotkey_enabled);
        let parsed: AppSettings = serde_json::from_str("{}").unwrap();
        assert!(!parsed.hotkey_enabled);
    }

    #[test]
    fn settings_round_trip_on_disk() {
        let dir = std::env::temp_dir().join(format!("pk-ar-settings-test-{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);

        assert!(!load(&dir).hotkey_enabled);
        save(
            &dir,
            &AppSettings {
                hotkey_enabled: true,
            },
        )
        .unwrap();
        assert!(load(&dir).hotkey_enabled);

        let _ = fs::remove_dir_all(&dir);
    }
}
