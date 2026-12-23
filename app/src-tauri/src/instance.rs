//! Commands the installer runs (`--quit`, `--uninstall-cleanup`), and finding the
//! PK AUDIO ROUTER instance that is already running.

/// Must match `identifier` in tauri.conf.json: tauri-plugin-single-instance names its
/// message window after it on Windows (class `{identifier}-sic`, title `{identifier}-siw`).
pub const APP_IDENTIFIER: &str = "com.pkpranav.pkaudiorouter";

/// Closes the running instance the way Quit in the tray does (Listen Together off, previous
/// default output back) and waits for it to exit. The installer runs it before replacing files.
pub const QUIT_ARG: &str = "--quit";
/// `--quit`, then puts audio endpoints back and restores the previous output if a crash left it
/// on the virtual sink. The uninstaller runs it before removing files.
pub const UNINSTALL_CLEANUP_ARG: &str = "--uninstall-cleanup";
/// Internal: a second instance started with this hands it to the running instance (through
/// tauri-plugin-single-instance), which then quits. See [`quit_running_instance`].
pub const FORWARD_QUIT_ARG: &str = "--forward-quit";

#[cfg(target_os = "windows")]
mod imp {
    use std::path::Path;
    use std::process::Command;
    use std::time::Duration;

    use windows::Win32::Foundation::{CloseHandle, WAIT_OBJECT_0};
    use windows::Win32::System::Threading::{OpenProcess, PROCESS_SYNCHRONIZE, WaitForSingleObject};
    use windows::Win32::UI::WindowsAndMessaging::{FindWindowW, GetWindowThreadProcessId};
    use windows::core::PCWSTR;

    use super::{APP_IDENTIFIER, FORWARD_QUIT_ARG};

    const QUIT_TIMEOUT: Duration = Duration::from_secs(20);

    pub(crate) fn wide(s: &str) -> Vec<u16> {
        s.encode_utf16().chain(std::iter::once(0)).collect()
    }

    pub fn running_instance_pid() -> Option<u32> {
        let class = wide(&format!("{APP_IDENTIFIER}-sic"));
        let title = wide(&format!("{APP_IDENTIFIER}-siw"));
        let hwnd = unsafe { FindWindowW(PCWSTR(class.as_ptr()), PCWSTR(title.as_ptr())) }.ok()?;
        let mut pid = 0u32;
        unsafe { GetWindowThreadProcessId(hwnd, Some(&mut pid)) };
        (pid != 0 && pid != std::process::id()).then_some(pid)
    }

    pub fn quit_running_instance(exe: &Path) -> bool {
        let Some(pid) = running_instance_pid() else {
            return true;
        };
        let process = unsafe { OpenProcess(PROCESS_SYNCHRONIZE, false, pid) }.ok();

        let _ = Command::new(exe).arg(FORWARD_QUIT_ARG).status();

        match process {
            Some(handle) => {
                let ms = QUIT_TIMEOUT.as_millis() as u32;
                let exited = unsafe { WaitForSingleObject(handle, ms) } == WAIT_OBJECT_0;
                unsafe {
                    let _ = CloseHandle(handle);
                }
                exited
            }
            None => running_instance_pid().is_none(),
        }
    }

    pub fn write_pid_file(_config_dir: &Path) {}
    pub fn remove_pid_file(_config_dir: &Path) {}
}

#[cfg(not(target_os = "windows"))]
mod imp {
    use std::fs;
    use std::path::{Path, PathBuf};
    use std::process::Command;
    use std::thread;
    use std::time::{Duration, Instant};

    const PID_FILE: &str = "instance.pid";

    fn pid_path(config_dir: &Path) -> PathBuf {
        config_dir.join(PID_FILE)
    }

    fn default_config_dir() -> PathBuf {
        std::env::var_os("PK_AUDIO_ROUTER_CONFIG_DIR")
            .filter(|v| !v.is_empty())
            .map(PathBuf::from)
            .unwrap_or_else(|| ar_router::RouterOptions::default().config_dir)
    }

    fn is_pid_alive(pid: u32) -> bool {
        Path::new(&format!("/proc/{pid}")).exists()
    }

    pub fn running_instance_pid() -> Option<u32> {
        let text = fs::read_to_string(pid_path(&default_config_dir())).ok()?;
        let pid: u32 = text.trim().parse().ok()?;
        (pid != 0 && pid != std::process::id() && is_pid_alive(pid)).then_some(pid)
    }

    pub fn quit_running_instance(_exe: &Path) -> bool {
        let Some(pid) = running_instance_pid() else {
            return true;
        };
        let _ = Command::new("kill")
            .args(["-TERM", &pid.to_string()])
            .status();
        let deadline = Instant::now() + Duration::from_secs(20);
        while Instant::now() < deadline {
            if !is_pid_alive(pid) {
                return true;
            }
            thread::sleep(Duration::from_millis(100));
        }
        false
    }

    pub fn write_pid_file(config_dir: &Path) {
        let _ = fs::create_dir_all(config_dir);
        let _ = fs::write(pid_path(config_dir), std::process::id().to_string());
    }

    pub fn remove_pid_file(config_dir: &Path) {
        let _ = fs::remove_file(pid_path(config_dir));
    }
}

pub use imp::{quit_running_instance, remove_pid_file, running_instance_pid, write_pid_file};

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn identifier_matches_tauri_config() {
        let conf: serde_json::Value =
            serde_json::from_str(include_str!("../tauri.conf.json")).unwrap();
        assert_eq!(conf["identifier"].as_str(), Some(APP_IDENTIFIER));
    }

    #[cfg(target_os = "windows")]
    #[test]
    fn wide_strings_are_nul_terminated() {
        assert_eq!(imp::wide("ab"), vec![u16::from(b'a'), u16::from(b'b'), 0]);
    }
}
