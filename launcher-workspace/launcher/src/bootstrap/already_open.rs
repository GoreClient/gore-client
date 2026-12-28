//! A second GoreClient.exe brings the copy that is already open to the front.
use std::{ffi::OsStr, os::windows::ffi::OsStringExt, path::PathBuf};
use windows_sys::{
    Win32::{
        Foundation::{CloseHandle, HWND, LPARAM},
        System::Threading::{GetCurrentProcessId, OpenProcess, PROCESS_QUERY_LIMITED_INFORMATION, QueryFullProcessImageNameW},
        UI::WindowsAndMessaging::{
            EnumWindows, GWL_EXSTYLE, GetWindowLongW, GetWindowTextLengthW, GetWindowThreadProcessId, IsIconic, IsWindowVisible,
            SW_RESTORE, SetForegroundWindow, ShowWindow, WS_EX_TOOLWINDOW,
        },
    },
    core::BOOL,
};

fn image(id: u32) -> Option<PathBuf> {
    unsafe {
        let handle = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, 0, id);
        if handle.is_null() { return None; }
        let mut name = vec![0u16; 32768];
        let mut length = name.len() as u32;
        let ok = QueryFullProcessImageNameW(handle, 0, name.as_mut_ptr(), &mut length) != 0;
        CloseHandle(handle);
        ok.then(|| PathBuf::from(std::ffi::OsString::from_wide(&name[..length as usize])))
    }
}
struct Search { own: u32, outer: Option<PathBuf>, launcher: HWND, updater: HWND }
unsafe extern "system" fn visit(window: HWND, data: LPARAM) -> BOOL {
    let search = unsafe { &mut *(data as *mut Search) };
    let mut id = 0;
    unsafe { GetWindowThreadProcessId(window, &mut id) };
    let shown = unsafe {
        IsWindowVisible(window) != 0 && GetWindowTextLengthW(window) > 0
            && GetWindowLongW(window, GWL_EXSTYLE) as u32 & WS_EX_TOOLWINDOW == 0
    };
    if id == search.own || !shown { return 1; }
    let Some(image) = image(id) else { return 1 };
    // Windows lists the front window first; keep the first of each kind.
    if image.file_name() == Some(OsStr::new("gore.exe")) {
        if search.launcher.is_null() { search.launcher = window; }
    } else if search.updater.is_null() && Some(&image) == search.outer.as_ref() {
        search.updater = window;
    }
    1
}
fn window() -> Option<HWND> {
    let mut search = Search {
        own: unsafe { GetCurrentProcessId() }, outer: std::env::current_exe().ok(),
        launcher: std::ptr::null_mut(), updater: std::ptr::null_mut(),
    };
    unsafe { EnumWindows(Some(visit), (&raw mut search) as LPARAM) };
    let window = if search.launcher.is_null() { search.updater } else { search.launcher };
    (!window.is_null()).then_some(window)
}
pub(super) fn on_screen() -> bool { window().is_some() }
/// False when nothing of ours has a window to show.
pub(super) fn bring_forward() -> bool {
    let Some(window) = window() else { return false };
    unsafe {
        if IsIconic(window) != 0 { ShowWindow(window, SW_RESTORE); }
        SetForegroundWindow(window);
    }
    true
}
