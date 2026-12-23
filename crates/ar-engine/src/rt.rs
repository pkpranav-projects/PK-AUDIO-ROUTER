//! Real-time thread priority helpers (MMCSS on Windows; best-effort no-op on Linux).

#[cfg(target_os = "windows")]
mod imp {
    use windows::Win32::Foundation::HANDLE;
    use windows::Win32::System::Threading::{
        AvRevertMmThreadCharacteristics, AvSetMmThreadCharacteristicsW,
    };
    use windows_core::w;

    pub struct MmcssGuard {
        handle: HANDLE,
    }

    impl Drop for MmcssGuard {
        fn drop(&mut self) {
            // SAFETY: `self.handle` was returned by `AvSetMmThreadCharacteristicsW` on this thread.
            unsafe {
                let _ = AvRevertMmThreadCharacteristics(self.handle);
            }
        }
    }

    pub fn boost_current_thread() -> Option<MmcssGuard> {
        let mut task_index = 0u32;
        // SAFETY: Passing a static null-terminated wide string and a valid mutable `task_index`.
        let handle =
            unsafe { AvSetMmThreadCharacteristicsW(w!("Pro Audio"), &mut task_index) }.ok()?;
        if handle.is_invalid() {
            None
        } else {
            Some(MmcssGuard { handle })
        }
    }
}

#[cfg(not(target_os = "windows"))]
mod imp {
    pub struct MmcssGuard;

    pub fn boost_current_thread() -> Option<MmcssGuard> {
        None
    }
}

pub use imp::{MmcssGuard, boost_current_thread};
