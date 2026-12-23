//! Thread apartment initialization helpers (COM MTA on Windows; no-op on Linux).

#[cfg(target_os = "windows")]
pub fn init_mta() -> anyhow::Result<()> {
    use anyhow::Context;
    use windows::Win32::Foundation::{RPC_E_CHANGED_MODE, S_FALSE};

    let hr = wasapi::initialize_mta();
    if hr.is_ok() || hr == S_FALSE || hr == RPC_E_CHANGED_MODE {
        Ok(())
    } else {
        hr.ok()
            .context("failed to initialize COM in multithreaded apartment")
    }
}

#[cfg(not(target_os = "windows"))]
pub fn init_mta() -> anyhow::Result<()> {
    Ok(())
}
