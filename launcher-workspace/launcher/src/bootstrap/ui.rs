#[path = "ink.rs"]
mod ink;
// Native, double-buffered splash. Network and disk work stay on the worker thread.
use anyhow::Result;
use std::{
    io::{self, Read},
    ptr::null_mut,
    sync::{
        Arc,
        atomic::{AtomicBool, Ordering},
    },
    thread,
    time::{Duration, Instant},
};
use tao::{
    dpi::{LogicalSize, PhysicalPosition},
    event::{ElementState, Event, MouseButton, WindowEvent},
    event_loop::{ControlFlow, EventLoopBuilder},
    platform::{run_return::EventLoopExtRunReturn, windows::WindowExtWindows},
    window::{CursorIcon, Window, WindowBuilder},
};
use windows_sys::Win32::{
    Foundation::{HWND, RECT},
    Graphics::Gdi::*,
    UI::WindowsAndMessaging::{
        MB_ICONERROR, MB_ICONINFORMATION, MB_OK, MessageBoxW, SPI_GETCLIENTAREAANIMATION,
        SystemParametersInfoW,
    },
};

pub(super) enum Status {
    Step(&'static str, &'static str),
    Download(u64, u64),
    Handoff,
    End(Option<String>),
}

pub(super) struct Transfer<'a, R> {
    input: R,
    received: u64,
    total: u64,
    last: Instant,
    send: &'a dyn Fn(Status),
}

impl<'a, R> Transfer<'a, R> {
    pub fn new(input: R, total: u64, send: &'a dyn Fn(Status)) -> Self {
        send(Status::Download(0, total));
        Self {
            input,
            received: 0,
            total,
            last: Instant::now(),
            send,
        }
    }
}

impl<R: Read> Read for Transfer<'_, R> {
    fn read(&mut self, buf: &mut [u8]) -> io::Result<usize> {
        let n = self.input.read(buf)?;
        self.received = self.received.saturating_add(n as u64);
        if n != 0
            && self.received <= self.total
            && (self.received == self.total || self.last.elapsed() >= Duration::from_millis(40))
        {
            (self.send)(Status::Download(self.received, self.total));
            self.last = Instant::now();
        }
        Ok(n)
    }
}

fn wide(text: &str) -> Vec<u16> {
    text.encode_utf16().chain(Some(0)).collect()
}

pub(super) fn dialog(message: &str, error: bool) {
    #[cfg(feature = "gore-updater-qa")]
    if let Some(file) = std::env::var_os("GORE_QA_DIALOG") { let _ = std::fs::write(file, message); return; }
    let icon = if error {
        MB_ICONERROR
    } else {
        MB_ICONINFORMATION
    };
    unsafe {
        MessageBoxW(
            null_mut(),
            wide(message).as_ptr(),
            wide("Gore Client").as_ptr(),
            MB_OK | icon,
        );
    }
}

const WIDTH: i32 = 480;
const HEIGHT: i32 = 314;

struct Splash {
    title: String,
    detail: String,
    count: String,
    progress: Option<f32>,
    hover: bool,
    animate: bool,
    pixels: Vec<u32>,
    strip: Vec<u32>,
}

impl Splash {
    fn new() -> Self {
        let mut enabled = 0i32;
        unsafe {
            SystemParametersInfoW(SPI_GETCLIENTAREAANIMATION, 0, (&raw mut enabled).cast(), 0);
        }
        Self {
            title: "Starting Gore Client".into(),
            detail: "Preparing the launcher".into(),
            count: String::new(),
            progress: None,
            hover: false,
            animate: enabled != 0,
            pixels: vec![0; 256 * 256],
            strip: Vec::new(),
        }
    }
    fn receive(&mut self, status: Status) {
        match status {
            Status::Step(title, detail) => {
                self.title = title.into();
                self.detail = detail.into();
                self.progress = None;
                self.count.clear();
            }
            Status::Download(bytes, total) if total > 0 && bytes <= total => {
                self.title = "Downloading update".into();
                self.detail = format!("{:.1} of {:.1} MB", bytes as f64 / 1e6, total as f64 / 1e6);
                self.count = format!("{}%", bytes.saturating_mul(100) / total);
                self.progress = Some((bytes as f64 / total as f64) as f32);
            }
            _ => {}
        }
    }
    fn paint(&mut self, window: &Window, time: f32) {
        let hwnd = window.hwnd() as HWND;
        let size = window.inner_size();
        let (w, h) = (size.width as i32, size.height as i32);
        if w <= 0 || h <= 0 {
            return;
        }
        unsafe {
            let screen = GetDC(hwnd);
            if screen.is_null() {
                return;
            }
            let dc = CreateCompatibleDC(screen);
            if dc.is_null() {
                ReleaseDC(hwnd, screen);
                return;
            }
            let bitmap = CreateCompatibleBitmap(screen, w, h);
            if !bitmap.is_null() {
                let old = SelectObject(dc, bitmap);
                self.render(dc, w, h, time);
                BitBlt(screen, 0, 0, w, h, dc, 0, 0, SRCCOPY);
                SelectObject(dc, old);
                DeleteObject(bitmap);
            }
            DeleteDC(dc);
            ReleaseDC(hwnd, screen);
        }
    }
    fn render(&mut self, dc: HDC, w: i32, h: i32, time: f32) {
        ink::ink(&mut self.pixels, time, self.progress, self.animate);
        let px = |x: i32| (x * w + WIDTH / 2) / WIDTH;
        let py = |y: i32| (y * h + HEIGHT / 2) / HEIGHT;
        unsafe {
            let fill = |left, top, right, bottom, color| {
                if right <= left || bottom <= top {
                    return;
                }
                SetDCBrushColor(dc, color);
                FillRect(
                    dc,
                    &RECT {
                        left,
                        top,
                        right,
                        bottom,
                    },
                    GetStockObject(DC_BRUSH),
                );
            };
            let draw = |x, y, cx, cy, src: &[u32], sw: i32, sh: i32| {
                let mut info = BITMAPINFO::default();
                info.bmiHeader.biSize = size_of::<BITMAPINFOHEADER>() as u32;
                info.bmiHeader.biWidth = sw;
                info.bmiHeader.biHeight = -sh;
                info.bmiHeader.biPlanes = 1;
                info.bmiHeader.biBitCount = 32;
                StretchDIBits(
                    dc,
                    x,
                    y,
                    cx,
                    cy,
                    0,
                    0,
                    sw,
                    sh,
                    src.as_ptr().cast(),
                    &info,
                    DIB_RGB_COLORS,
                    SRCCOPY,
                );
            };
            fill(0, 0, w, h, 0x221c35);
            SetStretchBltMode(dc, HALFTONE);
            fill(1, 1, w - 1, h - 1, 0);
            draw(
                (w - px(204)) / 2,
                py(10),
                px(204),
                py(204),
                &self.pixels,
                256,
                256,
            );
            SetBkMode(dc, TRANSPARENT as i32);
            let label = |text: &str, x1, y1, x2, y2, size, weight, color, alignment| {
                let font = CreateFontW(
                    -py(size),
                    0,
                    0,
                    0,
                    weight,
                    0,
                    0,
                    0,
                    1,
                    0,
                    0,
                    5,
                    0,
                    wide("Segoe UI").as_ptr(),
                );
                let old = SelectObject(dc, font);
                SetTextColor(dc, color);
                let mut rect = RECT {
                    left: px(x1),
                    top: py(y1),
                    right: px(x2),
                    bottom: py(y2),
                };
                DrawTextW(
                    dc,
                    wide(text).as_ptr(),
                    -1,
                    &mut rect,
                    alignment | DT_VCENTER | DT_SINGLELINE | DT_NOPREFIX | DT_END_ELLIPSIS,
                );
                SelectObject(dc, old);
                DeleteObject(font);
            };
            label("Gore Client", 20, 8, 166, 36, 14, 600, 0xddd9e6, DT_LEFT);
            label(
                "\u{00d7}",
                438,
                0,
                480,
                40,
                23,
                400,
                if self.hover { 0x6651ef } else { 0xaaa5b5 },
                DT_CENTER,
            );
            label(&self.title, 28, 211, 391, 245, 22, 600, 0xf5f4fb, DT_LEFT);
            label(&self.count, 377, 211, 452, 245, 20, 600, 0xf5f4fb, DT_RIGHT);
            label(&self.detail, 29, 244, 452, 268, 14, 400, 0xb3afbf, DT_LEFT);
            // One continuous channel. Only its light changes over time; the transfer
            // boundary is clipped to the signed download's received-byte count.
            let len = (px(452) - px(29)).max(1);
            self.strip.resize(len as usize, 0);
            ink::rail(&mut self.strip, time, self.progress, self.animate);
            draw(px(29), py(276), len, py(287) - py(276), &self.strip, len, 1);
        }
    }
}
type Dispatch = Box<dyn Fn(Status) + Send>;

pub(super) fn open<F>(work: F)
where
    F: FnOnce(Arc<AtomicBool>, Dispatch) -> Result<()> + Send + 'static,
{
    let mut events = EventLoopBuilder::<Status>::with_user_event().build();
    use tao::platform::windows::{IconExtWindows, WindowBuilderExtWindows};
    let gore_icon = |px: u32| tao::window::Icon::from_resource(101, Some(tao::dpi::PhysicalSize::new(px, px))).ok();
    let window = match WindowBuilder::new()
        .with_window_icon(gore_icon(16))
        .with_taskbar_icon(gore_icon(32))
        .with_title("Gore Client")
        .with_visible(false)
        .with_decorations(false)
        .with_background_color((0, 0, 0, 255))
        .with_resizable(false)
        .with_inner_size(LogicalSize::new(WIDTH, HEIGHT))
        .build(&events)
    {
        Ok(window) => window,
        Err(_) => return dialog("Could not open the Gore Client startup window.", true),
    };
    if let Some(display) = window
        .current_monitor()
        .or_else(|| window.primary_monitor())
    {
        let origin = display.position();
        let screen = display.size();
        let size = window.outer_size();
        window.set_outer_position(PhysicalPosition::new(
            origin.x + screen.width.saturating_sub(size.width) as i32 / 2,
            origin.y + screen.height.saturating_sub(size.height) as i32 / 2,
        ));
    }
    let cancel = Arc::new(AtomicBool::new(false));
    let requested = Arc::clone(&cancel);
    let proxy = events.create_proxy();
    let worker = thread::Builder::new()
        .name("gore-verified-startup".into())
        .spawn(move || {
            let events = proxy.clone();
            let send: Dispatch = Box::new(move |event| {
                let _ = events.send_event(event);
            });
            let result =
                std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| work(requested, send)));
            let error = match result {
                Ok(Ok(())) => None,
                Ok(Err(error)) => Some(error),
                Err(_) => Some(anyhow::anyhow!("the updater itself crashed")),
            };
            let _ = proxy.send_event(Status::End(error.and_then(|error| {
                let reason = crate::reason::of(&error);
                crate::log::note(&format!("did not start, {reason:?}: {error:#}"));
                // Opening it twice shows the copy that is already open.
                if reason == crate::reason::Reason::AlreadyOpen && crate::already_open::bring_forward() { return None; }
                Some(crate::reason::text(reason, crate::log::ready()))
            })));
        });
    let worker = match worker {
        Ok(worker) => worker,
        Err(_) => return dialog("Could not start the Gore Client update check.", true),
    };
    let mut splash = Splash::new();
    let start = Instant::now();
    let mut next = start;
    let mut shown = true;
    window.set_visible(true);
    window.request_redraw();
    events.run_return(|event, _, control| {
        let mut close = false;
        match event {
            Event::WindowEvent { event, .. } if shown => match event {
                WindowEvent::CloseRequested => close = true,
                WindowEvent::CursorMoved { position, .. } => {
                    let p = position.to_logical::<f64>(window.scale_factor());
                    splash.hover = p.x >= (WIDTH - 42) as f64 && p.x < WIDTH as f64 && (0.0..40.0).contains(&p.y);
                    window.set_cursor_icon(if splash.hover { CursorIcon::Hand } else { CursorIcon::Default });
                    if !splash.animate { window.request_redraw(); }
                }
                WindowEvent::CursorLeft { .. } => { splash.hover = false; window.request_redraw(); }
                WindowEvent::MouseInput { state: ElementState::Pressed, button: MouseButton::Left, .. } => {
                    if splash.hover { close = true; } else { let _ = window.drag_window(); }
                }
                _ => {}
            },
            Event::UserEvent(Status::Handoff) => {
                shown = false;
                window.set_visible(false);
            }
            Event::UserEvent(Status::End(message)) => {
                window.set_visible(false);
                if let Some(message) = message.filter(|_| !cancel.load(Ordering::Acquire)) { dialog(&message, true); }
                *control = ControlFlow::Exit;
                return;
            }
            Event::UserEvent(status) if shown && !cancel.load(Ordering::Acquire) => {
                splash.receive(status);
                window.request_redraw();
            }
            Event::MainEventsCleared if shown && splash.animate && Instant::now() >= next => {
                next = Instant::now() + Duration::from_millis(24);
                window.request_redraw();
            }
            Event::RedrawRequested(_) if shown => splash.paint(&window, start.elapsed().as_secs_f32()),
            _ => {}
        }
        if close {
            cancel.store(true, Ordering::Release);
            splash.receive(Status::Step("Canceling", "Waiting for the current check to stop"));
            window.request_redraw();
        }
        *control = if shown && splash.animate { ControlFlow::WaitUntil(next) } else { ControlFlow::Wait };
    });
    let _ = worker.join();
}

#[cfg(test)]
mod motion_tests {
    use super::*;
    #[test]
    fn transfer_tracks_actual_bytes_and_does_not_duplicate_eof() {
        let events = std::cell::RefCell::new(Vec::new());
        let capture = |s| {
            if let Status::Download(n, total) = s {
                events.borrow_mut().push((n, total))
            }
        };
        let mut reader = Transfer::new(&b"hello"[..], 5, &capture);
        let mut sink = Vec::new();
        reader.read_to_end(&mut sink).unwrap();
        let mut buf = [0; 2];
        assert_eq!(reader.read(&mut buf).unwrap(), 0);
        assert_eq!(sink, b"hello");
        let got = events.borrow();
        assert_eq!(got.first(), Some(&(0, 5)));
        assert_eq!(got.last(), Some(&(5, 5)));
        assert_eq!(got.iter().filter(|&&(n, _)| n == 5).count(), 1);
    }
    #[test]
    fn short_download_does_not_complete() {
        let called = std::cell::Cell::new(false);
        let capture = |s| {
            if let Status::Download(n, total) = s {
                if n >= total {
                    called.set(true)
                }
            }
        };
        let mut reader = Transfer::new(&b"hello"[..], 9, &capture);
        std::io::copy(&mut reader, &mut io::sink()).unwrap();
        assert!(!called.get());
    }
    #[test]
    #[ignore = "offscreen fixture: requires an output directory"]
    fn paint_to_memory() -> anyhow::Result<()> {
        let dir = std::path::PathBuf::from(std::env::var("GORE_PREVIEW_DIR")?);
        let mut splash = Splash::new();
        splash.animate = true;
        unsafe {
            let dc = CreateCompatibleDC(null_mut());
            assert!(!dc.is_null());
            let mut info = BITMAPINFO::default();
            info.bmiHeader.biSize = size_of::<BITMAPINFOHEADER>() as u32;
            info.bmiHeader.biWidth = WIDTH;
            info.bmiHeader.biHeight = -HEIGHT;
            info.bmiHeader.biPlanes = 1;
            info.bmiHeader.biBitCount = 32;
            let mut bits = null_mut();
            let bmp = CreateDIBSection(dc, &info, DIB_RGB_COLORS, &mut bits, null_mut(), 0);
            assert!(!bmp.is_null() && !bits.is_null());
            let old = SelectObject(dc, bmp);
            for i in 0..=95 {
                let frame = match i {
                    0..=26 => Status::Step("Checking for updates", "Contacting Gore Client"),
                    27..=66 => Status::Download(44542847 * (i - 27) as u64 / 39, 44542847),
                    67..=75 => Status::Step("Verifying update", "Checking the package contents"),
                    76..=85 => Status::Step("Installing update", "Unpacking files"),
                    _ => Status::Step("Opening Gore Client", "Update verified"),
                };
                splash.receive(frame);
                splash.render(dc, WIDTH, HEIGHT, i as f32 / 24.);
                GdiFlush();
                let bytes =
                    std::slice::from_raw_parts(bits.cast::<u8>(), (WIDTH * HEIGHT * 4) as usize);
                std::fs::write(dir.join(format!("frame-{i:03}.bgra")), bytes)?;
            }
            SelectObject(dc, old);
            DeleteObject(bmp);
            DeleteDC(dc);
        }
        Ok(())
    }
}
