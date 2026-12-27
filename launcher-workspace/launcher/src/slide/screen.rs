//! Waiting for the screen without keeping a processor core busy, as the OpenGL driver does.
use std::{ptr::null, time::{Duration, Instant}};
use windows_sys::Win32::{Foundation::HWND, Graphics::{Dwm::DwmFlush, Gdi::*}};

// Documented in d3dkmthk.h. Windows itself sleeps until this one screen starts its next picture.
#[repr(C)]
struct OpenAdapter { hdc: HDC, adapter: u32, luid: [u32; 2], source: u32 }
#[repr(C)]
struct Blank { adapter: u32, device: u32, source: u32 }
#[link(name = "gdi32", kind = "raw-dylib")]
unsafe extern "system" {
    fn D3DKMTOpenAdapterFromHdc(a: *mut OpenAdapter) -> i32;
    fn D3DKMTWaitForVerticalBlankEvent(a: *const Blank) -> i32;
    fn D3DKMTCloseAdapter(a: *const u32) -> i32;
}

pub struct Screen {
    name: [u16; 32],
    blank: Option<Blank>,
    seen: Option<Instant>,
    last: Instant,
    /// Seconds one refresh takes.
    pub refresh: f32,
}
impl Screen {
    pub fn new() -> Self {
        Self { name: [0; 32], blank: None, seen: None, last: Instant::now(), refresh: 1. / 60. }
    }
    /// Follows the window to another screen or refresh rate. Looks once a second.
    pub fn follow(&mut self, window: HWND) {
        if window.is_null() || self.seen.is_some_and(|t| t.elapsed().as_secs_f32() < 1.) {
            return;
        }
        self.seen = Some(Instant::now());
        unsafe {
            let mut info: MONITORINFOEXW = std::mem::zeroed();
            info.monitorInfo.cbSize = size_of::<MONITORINFOEXW>() as u32;
            let mut mode: DEVMODEW = std::mem::zeroed();
            mode.dmSize = size_of::<DEVMODEW>() as u16;
            let ok = GetMonitorInfoW(MonitorFromWindow(window, MONITOR_DEFAULTTONEAREST), (&raw mut info).cast::<MONITORINFO>()) != 0
                && EnumDisplaySettingsW(info.szDevice.as_ptr(), ENUM_CURRENT_SETTINGS, &mut mode) != 0;
            // 0 and 1 mean "the default".
            self.refresh = if ok && mode.dmDisplayFrequency > 1 { 1. / (mode.dmDisplayFrequency as f32).clamp(24., 500.) } else { 1. / 60. };
            if !ok || (self.name == info.szDevice && self.blank.is_some()) {
                return;
            }
            self.close();
            self.name = info.szDevice;
            let hdc = CreateDCW(null(), info.szDevice.as_ptr(), null(), null());
            if !hdc.is_null() {
                let mut a = OpenAdapter { hdc, adapter: 0, luid: [0; 2], source: 0 };
                if D3DKMTOpenAdapterFromHdc(&mut a) == 0 {
                    self.blank = Some(Blank { adapter: a.adapter, device: 0, source: a.source });
                }
                DeleteDC(hdc);
            }
        }
    }
    /// Sleeps until the next picture is due, so none is made that nobody sees.
    pub fn wait(&mut self) {
        let from = Instant::now();
        // After a longer pause the answer to a click matters more than the beat.
        if self.last.elapsed().as_secs_f32() < self.refresh * 2.5 {
            let done = self.blank.as_ref().is_some_and(|b| unsafe { D3DKMTWaitForVerticalBlankEvent(b) } == 0);
            // A changed or sleeping screen fails or answers at once: use the desktop's beat instead.
            if !done {
                self.close();
                if unsafe { DwmFlush() } != 0 {
                    std::thread::sleep(Duration::from_secs_f32(self.refresh * 0.8));
                }
            }
            if self.last.elapsed().as_secs_f32() < self.refresh * 0.3 && from.elapsed().as_secs_f32() < 0.0002 {
                std::thread::sleep(Duration::from_secs_f32(self.refresh * 0.5));
            }
        }
        self.last = Instant::now();
    }
    fn close(&mut self) {
        if let Some(b) = self.blank.take() {
            unsafe { D3DKMTCloseAdapter(&b.adapter) };
        }
    }
}
impl Drop for Screen {
    fn drop(&mut self) {
        self.close();
    }
}
