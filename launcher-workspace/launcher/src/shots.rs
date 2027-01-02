//! The screenshots of both versions: a grid, one picture large, crop, copy and delete. Reading and decoding stay off the window's thread.
use super::*;
use image::{ImageFormat, ImageReader, Limits, RgbaImage};
use std::{collections::{HashMap, HashSet}, io::Cursor, sync::{Arc, Condvar, Mutex}};

const THUMB: (u32, u32) = (480, 270);
/// Small pictures kept for the grid, about half a megabyte each.
const KEPT: usize = 120;
const MAX_FILE: u64 = 256 * 1024 * 1024;

#[derive(Clone, PartialEq, Debug)]
pub(super) struct Shot {
    path: PathBuf,
    /// Newest first, also within one second.
    time: std::time::SystemTime,
    bytes: u64,
}
enum Want { Thumb(PathBuf), Full(PathBuf, usize), Copy(PathBuf, Option<[f32; 4]>), Crop(PathBuf, [f32; 4]), Delete(PathBuf) }
enum Out { List(Vec<Shot>), Thumb(PathBuf, Option<ColorImage>), Full(PathBuf, Option<(ColorImage, [u32; 2])>), Said(String), Saved(PathBuf) }
#[derive(Default)]
struct Line { jobs: Mutex<Vec<Want>>, bell: Condvar }

pub(super) struct Shots {
    dir: Option<PathBuf>,
    line: Arc<Line>,
    rx: mpsc::Receiver<Out>,
    list: Vec<Shot>,
    thumbs: HashMap<PathBuf, TextureHandle>,
    asked: HashSet<PathBuf>,
    bad: HashSet<PathBuf>,
    open: Option<PathBuf>,
    full: Option<(PathBuf, TextureHandle, [u32; 2])>,
    /// Left, top, right, bottom, each 0 to 1 of the picture.
    crop: Option<[f32; 4]>,
    grip: Option<(Grip, Pos2, [f32; 4])>,
    sure: bool,
}
#[derive(Clone, Copy, PartialEq)]
enum Grip { New, Move, Edge([i8; 2]) }

/// Where F2 saves in both versions.
fn folder() -> Option<PathBuf> {
    #[cfg(feature = "gore-ui-demo")]
    if let Some(d) = std::env::var_os("GORE_SHOTS_DIR") {
        return Some(d.into());
    }
    let roaming = PathBuf::from(std::env::var_os("APPDATA")?);
    roaming.is_absolute().then(|| roaming.join(".minecraft").join("screenshots").join("GoreClient"))
}
fn plain_file(path: &Path) -> Option<fs::Metadata> {
    use std::os::windows::fs::MetadataExt;
    let m = path.symlink_metadata().ok()?;
    (m.is_file() && m.file_attributes() & 0x400 == 0 && m.len() > 0 && m.len() <= MAX_FILE).then_some(m)
}
fn scan(dir: &Path) -> Vec<Shot> {
    let mut list: Vec<Shot> = fs::read_dir(dir).into_iter().flatten().flatten().filter_map(|e| {
        let path = e.path();
        path.extension().is_some_and(|x| x.eq_ignore_ascii_case("png")).then_some(())?;
        let m = plain_file(&path)?;
        Some(Shot { time: m.modified().ok()?, bytes: m.len(), path })
    }).collect();
    list.sort_by(|a, b| b.time.cmp(&a.time).then_with(|| b.path.cmp(&a.path)));
    list
}
/// Tells about every change in the folder the moment Windows does, and sleeps in between.
fn watch(dir: PathBuf, tx: mpsc::Sender<Out>, ctx: Context) {
    use windows_sys::Win32::{Foundation::{INVALID_HANDLE_VALUE, WAIT_OBJECT_0}, Storage::FileSystem::*, System::Threading::{INFINITE, WaitForSingleObject}};
    use std::os::windows::ffi::OsStrExt;
    let wide: Vec<u16> = dir.as_os_str().encode_wide().chain([0]).collect();
    let mut last = None;
    loop {
        let bell = unsafe { FindFirstChangeNotificationW(wide.as_ptr(), 0, FILE_NOTIFY_CHANGE_FILE_NAME | FILE_NOTIFY_CHANGE_SIZE | FILE_NOTIFY_CHANGE_LAST_WRITE) };
        if bell == INVALID_HANDLE_VALUE {
            // No screenshot was ever taken, or the folder was removed.
            if last.as_ref() != Some(&vec![]) {
                last = Some(vec![]);
                if tx.send(Out::List(vec![])).is_err() { return; }
                ctx.request_repaint();
            }
            std::thread::sleep(Duration::from_secs(2));
            continue;
        }
        loop {
            let list = scan(&dir);
            if last.as_ref() != Some(&list) {
                last = Some(list.clone());
                if tx.send(Out::List(list)).is_err() {
                    unsafe { FindCloseChangeNotification(bell) };
                    return;
                }
                ctx.request_repaint();
            }
            if unsafe { WaitForSingleObject(bell, INFINITE) } != WAIT_OBJECT_0 || unsafe { FindNextChangeNotification(bell) } == 0 || !dir.is_dir() {
                break;
            }
        }
        unsafe { FindCloseChangeNotification(bell) };
        std::thread::sleep(Duration::from_millis(200));
    }
}
fn decode(path: &Path) -> Option<RgbaImage> {
    plain_file(path)?;
    let mut reader = ImageReader::with_format(Cursor::new(fs::read(path).ok()?), ImageFormat::Png);
    let mut limits = Limits::default();
    limits.max_image_width = Some(16384);
    limits.max_image_height = Some(16384);
    limits.max_alloc = Some(1 << 30);
    reader.limits(limits);
    Some(reader.decode().ok()?.into_rgba8())
}
fn fit(w: u32, h: u32, most: (u32, u32)) -> (u32, u32) {
    let k = (most.0 as f32 / w as f32).min(most.1 as f32 / h as f32).min(1.);
    (((w as f32 * k).round() as u32).max(1), ((h as f32 * k).round() as u32).max(1))
}
fn colors(img: &RgbaImage) -> ColorImage {
    ColorImage::from_rgba_unmultiplied([img.width() as usize, img.height() as usize], img)
}
/// The chosen part in whole pixels, never empty.
fn part(crop: [f32; 4], w: u32, h: u32) -> [u32; 4] {
    let x0 = ((crop[0] * w as f32).round() as u32).min(w - 1);
    let y0 = ((crop[1] * h as f32).round() as u32).min(h - 1);
    let x1 = ((crop[2] * w as f32).round() as u32).clamp(x0 + 1, w);
    let y1 = ((crop[3] * h as f32).round() as u32).clamp(y0 + 1, h);
    [x0, y0, x1 - x0, y1 - y0]
}
fn cut(img: RgbaImage, crop: Option<[f32; 4]>) -> RgbaImage {
    let Some(c) = crop else { return img };
    let [x, y, w, h] = part(c, img.width(), img.height());
    image::imageops::crop_imm(&img, x, y, w, h).to_image()
}
fn png(img: &RgbaImage) -> Result<Vec<u8>> {
    let mut out = Cursor::new(vec![]);
    img.write_to(&mut out, ImageFormat::Png)?;
    Ok(out.into_inner())
}
/// A new file beside the original, which stays as it is. Appears only once it is complete.
fn save_crop(path: &Path, crop: [f32; 4]) -> Result<PathBuf> {
    let bytes = png(&cut(decode(path).context("read the screenshot")?, Some(crop)))?;
    let stem = path.file_stem().context("name")?.to_string_lossy().into_owned();
    let temp = path.with_file_name(format!(".gore-crop-{}.tmp", uuid::Uuid::new_v4()));
    fs::write(&temp, bytes)?;
    let made = (1..1000).find_map(|n| {
        let to = path.with_file_name(if n == 1 { format!("{stem}_crop.png") } else { format!("{stem}_crop{n}.png") });
        match fs::hard_link(&temp, &to) {
            Ok(()) => Some(Ok(to)),
            Err(e) if e.kind() == std::io::ErrorKind::AlreadyExists => None,
            Err(e) => Some(Err(e)),
        }
    });
    let _ = fs::remove_file(&temp);
    Ok(made.context("too many copies")??)
}
/// As a PNG and as a plain bitmap, so every program can paste it.
fn copy(img: &RgbaImage) -> Result<()> {
    use windows_sys::Win32::{Foundation::GlobalFree, System::{DataExchange::*, Memory::*}};
    let (w, h) = img.dimensions();
    let row = (w as usize * 3).div_ceil(4) * 4;
    let mut dib = Vec::with_capacity(40 + row * h as usize);
    for v in [40, w, h, 1 | 24 << 16, 0, (row * h as usize) as u32, 2835, 2835, 0, 0] {
        dib.extend_from_slice(&v.to_le_bytes());
    }
    for y in (0..h).rev() {
        let at = dib.len();
        for x in 0..w {
            let p = img.get_pixel(x, y);
            dib.extend_from_slice(&[p[2], p[1], p[0]]);
        }
        dib.resize(at + row, 0);
    }
    let png = png(img)?;
    let name: Vec<u16> = "PNG\0".encode_utf16().collect();
    unsafe {
        // Another program can hold the clipboard for a moment.
        let mut tries = 0;
        while OpenClipboard(std::ptr::null_mut()) == 0 {
            tries += 1;
            anyhow::ensure!(tries < 40, "the clipboard is in use");
            std::thread::sleep(Duration::from_millis(25));
        }
        struct Open;
        impl Drop for Open { fn drop(&mut self) { unsafe { CloseClipboard() }; } }
        let _open = Open;
        anyhow::ensure!(EmptyClipboard() != 0, "empty the clipboard");
        for (kind, data) in [(RegisterClipboardFormatW(name.as_ptr()), &png), (8, &dib)] {
            let block = GlobalAlloc(GMEM_MOVEABLE, data.len());
            anyhow::ensure!(!block.is_null(), "not enough memory");
            let at = GlobalLock(block);
            if !at.is_null() {
                std::ptr::copy_nonoverlapping(data.as_ptr(), at.cast::<u8>(), data.len());
                GlobalUnlock(block);
            }
            if at.is_null() || SetClipboardData(kind, block).is_null() {
                GlobalFree(block);
                anyhow::bail!("fill the clipboard");
            }
        }
    }
    Ok(())
}
/// To the recycle bin, never for good.
fn recycle(path: &Path) -> Result<()> {
    use windows_sys::Win32::UI::Shell::*;
    use std::os::windows::ffi::OsStrExt;
    plain_file(path).context("find the screenshot")?;
    let from: Vec<u16> = path.as_os_str().encode_wide().chain([0, 0]).collect();
    let mut op: SHFILEOPSTRUCTW = unsafe { std::mem::zeroed() };
    op.wFunc = FO_DELETE;
    op.pFrom = from.as_ptr();
    op.fFlags = (FOF_ALLOWUNDO | FOF_NOCONFIRMATION | FOF_NOERRORUI | FOF_SILENT) as u16;
    let rc = unsafe { SHFileOperationW(&mut op) };
    anyhow::ensure!(rc == 0 && op.fAnyOperationsAborted == 0, "Windows refused ({rc})");
    Ok(())
}
fn work(line: Arc<Line>, tx: mpsc::Sender<Out>, ctx: Context) {
    loop {
        let job = {
            let mut jobs = line.jobs.lock().unwrap();
            // Last asked, first done: that is what is on screen now.
            loop {
                match jobs.pop() {
                    Some(j) => break j,
                    None => jobs = line.bell.wait(jobs).unwrap(),
                }
            }
        };
        let out = match job {
            Want::Thumb(p) => {
                let img = decode(&p).map(|i| { let (w, h) = fit(i.width(), i.height(), THUMB); colors(&image::imageops::thumbnail(&i, w, h)) });
                Out::Thumb(p, img)
            }
            Want::Full(p, side) => {
                let img = decode(&p).map(|i| {
                    let size = [i.width(), i.height()];
                    let (w, h) = fit(size[0], size[1], (side as u32, side as u32));
                    (if [w, h] == size { colors(&i) } else { colors(&image::imageops::thumbnail(&i, w, h)) }, size)
                });
                Out::Full(p, img)
            }
            Want::Copy(p, crop) => Out::Said(match decode(&p).context("read").and_then(|i| copy(&cut(i, crop))) {
                Ok(()) => "Copied. Paste it anywhere.".into(),
                Err(_) => "Could not copy the screenshot. Try again.".into(),
            }),
            Want::Crop(p, crop) => match save_crop(&p, crop) {
                Ok(to) => Out::Saved(to),
                Err(_) => Out::Said("Could not save the cropped screenshot.".into()),
            },
            Want::Delete(p) => Out::Said(match recycle(&p) {
                Ok(()) => "Moved to the Recycle Bin.".into(),
                Err(_) => "Could not delete the screenshot.".into(),
            }),
        };
        if tx.send(out).is_err() { return; }
        ctx.request_repaint();
    }
}
/// "27 Dec 2026, 10:24" from the name Minecraft gives.
fn caption(path: &Path) -> String {
    let stem = path.file_stem().unwrap_or_default().to_string_lossy();
    let b = stem.as_bytes();
    let num = |a: usize, z: usize| stem.get(a..z).filter(|s| s.bytes().all(|c| c.is_ascii_digit())).and_then(|s| s.parse::<usize>().ok());
    if b.len() >= 19 && b[4] == b'-' && b[7] == b'-' && b[10] == b'_' && b[13] == b'.' {
        if let (Some(y), Some(m @ 1..=12), Some(d), Some(h), Some(min)) = (num(0, 4), num(5, 7), num(8, 10), num(11, 13), num(14, 16)) {
            let month = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"][m - 1];
            return format!("{d} {month} {y}, {h:02}:{min:02}{}", if stem.contains("_crop") { ", cropped" } else { "" });
        }
    }
    stem.into_owned()
}
/// What a press at `p` takes hold of. `r` is the chosen part on screen.
fn grip(r: Rect, p: Pos2) -> Grip {
    let near = |a: f32, b: f32| (a - b).abs() <= 9.;
    let side = |v: f32, lo: f32, hi: f32| if near(v, lo) && (!near(v, hi) || v - lo < hi - v) { -1 } else if near(v, hi) { 1 } else { 0 };
    if !r.expand(9.).contains(p) { return Grip::New; }
    match [side(p.x, r.left(), r.right()), side(p.y, r.top(), r.bottom())] {
        [0, 0] => Grip::Move,
        e => Grip::Edge(e),
    }
}
/// The part after the hand moved from `from` to `to`, both 0 to 1 of the picture.
fn pulled(g: Grip, was: [f32; 4], from: Pos2, to: Pos2) -> [f32; 4] {
    let order = |a: f32, b: f32| (a.min(b).clamp(0., 1.), a.max(b).clamp(0., 1.));
    let d = to - from;
    match g {
        Grip::New => {
            let ((l, r), (t, b)) = (order(from.x, to.x), order(from.y, to.y));
            [l, t, r, b]
        }
        Grip::Move => {
            let (x, y) = (d.x.clamp(-was[0], 1. - was[2]), d.y.clamp(-was[1], 1. - was[3]));
            [was[0] + x, was[1] + y, was[2] + x, was[3] + y]
        }
        Grip::Edge([x, y]) => {
            let (l, r) = order(was[0] + if x < 0 { d.x } else { 0. }, was[2] + if x > 0 { d.x } else { 0. });
            let (t, b) = order(was[1] + if y < 0 { d.y } else { 0. }, was[3] + if y > 0 { d.y } else { 0. });
            [l, t, r, b]
        }
    }
}

impl Shots {
    pub(super) fn new(ctx: &Context) -> Self {
        let (tx, rx) = mpsc::channel();
        let line = Arc::new(Line::default());
        let dir = folder();
        for _ in 0..2 {
            let (line, tx, ctx) = (line.clone(), tx.clone(), ctx.clone());
            std::thread::spawn(move || work(line, tx, ctx));
        }
        if let Some(dir) = dir.clone() {
            let ctx = ctx.clone();
            std::thread::spawn(move || watch(dir, tx, ctx));
        }
        Self { dir, line, rx, list: vec![], thumbs: HashMap::new(), asked: HashSet::new(), bad: HashSet::new(), open: None, full: None, crop: None, grip: None, sure: false }
    }
    fn want(&self, w: Want) {
        self.line.jobs.lock().unwrap().push(w);
        self.line.bell.notify_one();
    }
    fn look_at(&mut self, path: Option<PathBuf>) {
        self.open = path;
        self.crop = None;
        self.grip = None;
        self.sure = false;
        if self.open.is_none() || self.full.as_ref().is_some_and(|f| Some(&f.0) != self.open.as_ref()) {
            self.full = None;
        }
    }
    pub(super) fn leave(&mut self) { self.look_at(None); }
    /// Takes in what the other threads finished. Gives back a line for the status.
    pub(super) fn tick(&mut self, ctx: &Context) -> Option<String> {
        let mut say = None;
        while let Ok(out) = self.rx.try_recv() {
            match out {
                Out::List(list) => {
                    // A file that changed is read again.
                    for s in &list {
                        if self.list.iter().any(|o| o.path == s.path && o != s) | self.bad.remove(&s.path) {
                            self.thumbs.remove(&s.path);
                            self.asked.remove(&s.path);
                        }
                    }
                    let here: HashSet<_> = list.iter().map(|s| &s.path).collect();
                    self.thumbs.retain(|p, _| here.contains(p));
                    self.asked.retain(|p| here.contains(p));
                    if let Some(at) = self.open.as_ref().filter(|p| !here.contains(p)).and_then(|p| self.list.iter().position(|s| &s.path == p)) {
                        // The open one is gone: show the one that took its place.
                        let next = (!list.is_empty()).then(|| list[at.min(list.len() - 1)].path.clone());
                        self.list = list;
                        self.look_at(next);
                    } else {
                        self.list = list;
                    }
                    // The newest is ready before anybody looks.
                    if let Some(p) = self.list.first().map(|s| s.path.clone()) { self.thumb(&p); }
                }
                Out::Thumb(p, Some(img)) => {
                    if self.asked.contains(&p) {
                        let t = ctx.load_texture("shot", img, TextureOptions::LINEAR);
                        self.thumbs.insert(p, t);
                    }
                }
                Out::Thumb(p, None) => { self.bad.insert(p); }
                Out::Full(p, Some((img, size))) => {
                    // Looked at again later, it is asked for again.
                    self.asked.remove(&p.with_extension("full"));
                    if self.open.as_ref() == Some(&p) {
                        let t = ctx.load_texture("shot-full", img, TextureOptions { mipmap_mode: Some(TextureFilter::Linear), ..TextureOptions::LINEAR });
                        self.full = Some((p, t, size));
                    }
                }
                Out::Full(p, None) => {
                    if self.open.as_ref() == Some(&p) {
                        self.bad.insert(p);
                    }
                }
                Out::Said(s) => say = Some(s),
                Out::Saved(p) => {
                    say = Some("Saved as a new screenshot. The original is unchanged.".into());
                    self.look_at(Some(p.clone()));
                    self.asked.insert(p.with_extension("full"));
                    self.want(Want::Full(p, ctx.input(|i| i.max_texture_side)));
                }
            }
        }
        say
    }
    fn thumb(&mut self, p: &Path) {
        if self.asked.insert(p.to_owned()) { self.want(Want::Thumb(p.to_owned())); }
    }
    pub(super) fn page(&mut self, ui: &mut Ui, status: &mut String) {
        if self.open.is_some() { self.one(ui, status) } else { self.grid(ui, status) }
    }
    fn grid(&mut self, ui: &mut Ui, status: &mut String) {
        ui.horizontal(|ui| {
            let n = self.list.len();
            ui.label(RichText::new(match n { 0 => "Press F2 in the game to take one.".into(), 1 => "1 screenshot".into(), _ => format!("{n} screenshots") }).color(SOFT));
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                if let Some(d) = self.dir.clone().filter(|_| n > 0) {
                    if button(ui, "Open folder", false).clicked() && show_folder(&d, None).is_err() {
                        *status = "Could not open the folder.".into();
                    }
                }
            });
        });
        ui.add_space(6.);
        const GAP: f32 = 14.;
        let wide = ui.available_width() - 20.;
        let columns = ((wide + GAP) / (250. + GAP)).floor().max(1.) as usize;
        let w = ((wide + GAP) / columns as f32 - GAP).floor();
        let tall = (w * 9. / 16.).round();
        let mut open = None;
        let mut seen = vec![];
        ui.spacing_mut().item_spacing = vec2(GAP, 12.);
        ScrollArea::vertical().id_salt("shots").auto_shrink([false, false]).show_rows(ui, tall + 24., self.list.len().div_ceil(columns), |ui, rows| {
            for row in rows {
                ui.horizontal(|ui| {
                    for shot in self.list.iter().skip(row * columns).take(columns) {
                        seen.push(shot.path.clone());
                        let (r, res) = ui.allocate_exact_size(vec2(w, tall + 24.), Sense::click());
                        let res = res.on_hover_cursor(CursorIcon::PointingHand);
                        let name = caption(&shot.path);
                        res.widget_info(|| WidgetInfo::labeled(WidgetType::Button, true, format!("Screenshot, {name}")));
                        let hot = ease(ui, res.id.with("hot"), res.hovered() || res.has_focus(), 0.14);
                        let pic = Rect::from_min_size(r.min, vec2(w, tall));
                        let p = ui.painter();
                        p.rect_filled(pic, 0, PANEL);
                        if let Some(t) = self.thumbs.get(&shot.path) {
                            fill(p, t, pic);
                        } else if self.bad.contains(&shot.path) {
                            p.text(pic.center(), Align2::CENTER_CENTER, "Can't be shown", FontId::proportional(15.), SOFT);
                        }
                        blade(p, Rect::from_min_max(pos2(pic.left(), pic.bottom() - 6.), pic.max), RED, hot);
                        p.text(pos2(r.left(), r.bottom() - 9.), Align2::LEFT_CENTER, &name, FontId::proportional(14.5), blend(SOFT, WHITE, hot));
                        focus_ring(ui, &res);
                        if res.clicked() { open = Some(shot.path.clone()); }
                    }
                });
            }
        });
        // The top row is asked for last, so it is decoded first.
        for p in seen.iter().rev() { self.thumb(p); }
        if self.thumbs.len() > KEPT.max(seen.len() * 2) {
            let keep: HashSet<_> = seen.iter().collect();
            self.thumbs.retain(|p, _| keep.contains(p));
            self.asked.retain(|p| keep.contains(p));
        }
        if open.is_some() { self.look_at(open); ui.ctx().request_repaint(); }
    }
    fn one(&mut self, ui: &mut Ui, status: &mut String) {
        let Some(path) = self.open.clone() else { return };
        let side = ui.input(|i| i.max_texture_side);
        if self.full.is_none() && !self.bad.contains(&path) && self.asked.insert(path.with_extension("full")) {
            self.want(Want::Full(path.clone(), side));
        }
        if self.full.is_some() { self.asked.remove(&path.with_extension("full")); }
        let at = self.list.iter().position(|s| s.path == path);
        let (mut go, mut back) = (0i32, false);
        ui.input_mut(|i| {
            if i.consume_key(Modifiers::NONE, Key::ArrowLeft) { go = -1; }
            if i.consume_key(Modifiers::NONE, Key::ArrowRight) { go = 1; }
            if i.consume_key(Modifiers::NONE, Key::Escape) { back = true; }
        });
        if back && self.crop.take().is_some() { back = false; }
        ui.horizontal(|ui| {
            if self.crop.is_some() {
                let c = self.crop.unwrap();
                let whole = c == [0., 0., 1., 1.];
                let size = self.full.as_ref().map(|f| part(c, f.2[0], f.2[1]));
                ui.label(RichText::new(size.map_or(String::new(), |s| if whole { "Drag over the part you want to keep.".into() } else { format!("{} x {}", s[2], s[3]) })).color(SOFT));
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if button(ui, "Cancel", false).clicked() { self.crop = None; }
                    ui.add_enabled_ui(!whole, |ui| {
                        if button(ui, "Copy", false).clicked() { *status = "Copying...".into(); self.want(Want::Copy(path.clone(), Some(c))); }
                        if button(ui, "Save copy", true).clicked() { *status = "Saving...".into(); self.want(Want::Crop(path.clone(), c)); }
                    });
                });
            } else {
                if button(ui, "Back", false).clicked() { back = true; }
                let size = self.full.as_ref().map_or(String::new(), |f| format!("  ·  {} x {}", f.2[0], f.2[1]));
                ui.label(RichText::new(format!("{}{size}", caption(&path))).color(SOFT));
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if self.sure {
                        if button(ui, "Keep", false).clicked() { self.sure = false; }
                        if button(ui, "Move to Recycle Bin", true).clicked() { self.sure = false; self.want(Want::Delete(path.clone())); }
                        return;
                    }
                    if button(ui, "Delete", false).clicked() { self.sure = true; }
                    if button(ui, "Show in folder", false).clicked() {
                        if let Some(d) = &self.dir { if show_folder(d, Some(&path)).is_err() { *status = "Could not open the folder.".into(); } }
                    }
                    if button(ui, "Copy", false).clicked() { *status = "Copying...".into(); self.want(Want::Copy(path.clone(), None)); }
                    ui.add_enabled_ui(self.full.is_some(), |ui| {
                        if button(ui, "Crop", true).clicked() { self.crop = Some([0., 0., 1., 1.]); status.clear(); }
                    });
                });
            }
        });
        ui.add_space(6.);
        let area = ui.available_rect_before_wrap();
        let (tex, size) = match &self.full {
            Some(f) => (Some(f.1.clone()), vec2(f.2[0] as f32, f.2[1] as f32)),
            // The small one stands in until the large one is ready.
            None => { let t = self.thumbs.get(&path).cloned(); let s = t.as_ref().map_or(vec2(16., 9.), |t| t.size_vec2()); (t, s) }
        };
        let k = (area.width() / size.x).min(area.height() / size.y);
        let pic = Rect::from_center_size(pos2(area.center().x, area.top() + size.y * k * 0.5), size * k);
        let p = ui.painter().clone();
        match &tex {
            Some(t) => { p.image(t.id(), pic, Rect::from_min_max(pos2(0., 0.), pos2(1., 1.)), Color32::WHITE); }
            None => {
                p.rect_filled(pic, 0, PANEL);
                if self.bad.contains(&path) { p.text(pic.center(), Align2::CENTER_CENTER, "This file can't be shown", FontId::proportional(17.), SOFT); }
            }
        }
        if self.crop.is_some() {
            self.cropper(ui, pic);
        } else if let Some(at) = at {
            for dir in [-1i32, 1] {
                let to = at as i32 + dir;
                if to < 0 || to as usize >= self.list.len() { continue; }
                let x = if dir < 0 { pic.left() + 30. } else { pic.right() - 30. };
                let r = Rect::from_center_size(pos2(x, pic.center().y), vec2(44., 72.));
                let res = ui.interact(r, Id::new(("shot-step", dir)), Sense::click()).on_hover_cursor(CursorIcon::PointingHand);
                res.widget_info(|| WidgetInfo::labeled(WidgetType::Button, true, if dir < 0 { "Newer screenshot" } else { "Older screenshot" }));
                let hot = ease(ui, res.id.with("hot"), res.hovered(), 0.14);
                p.rect_filled(r, 0, blend(Color32::from_black_alpha(120), DEEP, hot));
                let (c, d) = (r.center(), dir as f32);
                p.add(Shape::line(vec![c + vec2(-4. * d, -10.), c + vec2(5. * d, 0.), c + vec2(-4. * d, 10.)], Stroke::new(2.5, WHITE)));
                focus_ring(ui, &res);
                if res.clicked() { go = dir; }
            }
            if go != 0 {
                let to = at as i32 + go;
                if to >= 0 && (to as usize) < self.list.len() {
                    let p = self.list[to as usize].path.clone();
                    self.thumb(&p);
                    self.look_at(Some(p));
                    status.clear();
                    ui.ctx().request_repaint();
                }
            }
        }
        if back { self.leave(); status.clear(); ui.ctx().request_repaint(); }
    }
    fn cropper(&mut self, ui: &Ui, pic: Rect) {
        let Some(c) = self.crop else { return };
        let on = |c: [f32; 4]| Rect::from_min_max(pic.lerp_inside(vec2(c[0], c[1])), pic.lerp_inside(vec2(c[2], c[3])));
        let inside = |p: Pos2| pos2((p.x - pic.left()) / pic.width(), (p.y - pic.top()) / pic.height());
        let res = ui.interact(pic.expand(9.), Id::new("crop"), Sense::drag());
        let whole = c == [0., 0., 1., 1.];
        // With nothing chosen yet every press starts a new part.
        let hold = |p: Pos2| if whole { Grip::New } else { grip(on(c), p) };
        if let Some(p) = res.hover_pos().or(res.interact_pointer_pos()) {
            ui.ctx().set_cursor_icon(match self.grip.map_or_else(|| hold(p), |g| g.0) {
                Grip::New => CursorIcon::Crosshair,
                Grip::Move => CursorIcon::Move,
                Grip::Edge([0, _]) => CursorIcon::ResizeVertical,
                Grip::Edge([_, 0]) => CursorIcon::ResizeHorizontal,
                Grip::Edge([x, y]) => if x == y { CursorIcon::ResizeNwSe } else { CursorIcon::ResizeNeSw },
            });
        }
        if res.drag_started() {
            if let Some(p) = ui.input(|i| i.pointer.press_origin()) { self.grip = Some((hold(p), inside(p), c)); }
        }
        if let (Some((g, from, was)), Some(p)) = (self.grip, res.interact_pointer_pos()) {
            let next = pulled(g, was, from, inside(p));
            self.crop = Some(if (next[2] - next[0]) * pic.width() < 4. || (next[3] - next[1]) * pic.height() < 4. { was } else { next });
        }
        if res.drag_stopped() { self.grip = None; }
        let (r, p) = (on(self.crop.unwrap_or(c)), ui.painter());
        let dark = Color32::from_black_alpha(150);
        for shade in [
            Rect::from_min_max(pic.min, pos2(pic.right(), r.top())), Rect::from_min_max(pos2(pic.left(), r.bottom()), pic.max),
            Rect::from_min_max(pos2(pic.left(), r.top()), pos2(r.left(), r.bottom())), Rect::from_min_max(pos2(r.right(), r.top()), pos2(pic.right(), r.bottom())),
        ] { p.rect_filled(shade, 0, dark); }
        p.rect_stroke(r, 0, Stroke::new(1.5, WHITE), StrokeKind::Inside);
        for corner in [r.left_top(), r.right_top(), r.left_bottom(), r.right_bottom()] {
            p.rect_filled(Rect::from_center_size(corner, Vec2::splat(9.)), 0, RED);
        }
    }
}
/// Fills `r` and cuts off what does not fit its shape.
fn fill(p: &Painter, t: &TextureHandle, r: Rect) {
    let (s, want) = (t.size_vec2(), r.width() / r.height());
    let have = s.x / s.y;
    let cut = if have > want { vec2((1. - want / have) * 0.5, 0.) } else { vec2(0., (1. - have / want) * 0.5) };
    p.image(t.id(), r, Rect::from_min_max(cut.to_pos2(), (vec2(1., 1.) - cut).to_pos2()), Color32::WHITE);
}
fn show_folder(dir: &Path, file: Option<&Path>) -> Result<()> {
    let windows = PathBuf::from(std::env::var_os("SystemRoot").context("locate Windows")?);
    anyhow::ensure!(windows.is_absolute(), "invalid Windows directory");
    let mut c = Command::new(windows.join("explorer.exe"));
    match file {
        // Explorer wants the quotes only around the path.
        Some(f) => { c.raw_arg(format!("/select,\"{}\"", f.display())); }
        None => { c.arg(dir); }
    }
    c.stdin(Stdio::null()).stdout(Stdio::null()).stderr(Stdio::null()).spawn()?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    fn dir() -> PathBuf {
        let d = std::env::temp_dir().join(format!("gore-shots-{}", uuid::Uuid::new_v4()));
        fs::create_dir(&d).unwrap();
        d
    }
    fn picture(w: u32, h: u32) -> RgbaImage { RgbaImage::from_fn(w, h, |x, y| image::Rgba([x as u8, y as u8, 7, 255])) }
    #[test]
    fn shots_crop_saves_a_copy_and_keeps_the_original() {
        let d = dir();
        let p = d.join("2026-12-27_10.24.08.png");
        picture(100, 50).save(&p).unwrap();
        let before = fs::read(&p).unwrap();
        let a = save_crop(&p, [0.1, 0.2, 0.5, 0.6]).unwrap();
        let b = save_crop(&p, [0.1, 0.2, 0.5, 0.6]).unwrap();
        assert_eq!((a.file_name().unwrap().to_str(), b.file_name().unwrap().to_str()), (Some("2026-12-27_10.24.08_crop.png"), Some("2026-12-27_10.24.08_crop2.png")));
        let made = decode(&a).unwrap();
        assert_eq!((made.dimensions(), made.get_pixel(0, 0).0), ((40, 20), [10, 10, 7, 255]));
        assert_eq!(fs::read(&p).unwrap(), before);
        assert_eq!(scan(&d).len(), 3, "no unfinished files are left or listed");
        fs::remove_dir_all(d).unwrap();
    }
    #[test]
    fn shots_lists_newest_first_and_only_pictures() {
        let d = dir();
        for (n, t) in [("a.png", 10), ("b.PNG", 30), ("c.txt", 40), (".gore-f2-x.tmp", 50), ("d.png", 20)] {
            fs::write(d.join(n), b"x").unwrap();
            File::options().write(true).open(d.join(n)).unwrap().set_modified(std::time::UNIX_EPOCH + Duration::from_secs(1_000_000 + t)).unwrap();
        }
        fs::write(d.join("empty.png"), b"").unwrap();
        fs::create_dir(d.join("folder.png")).unwrap();
        let names: Vec<_> = scan(&d).iter().map(|s| s.path.file_name().unwrap().to_string_lossy().into_owned()).collect();
        assert_eq!(names, ["b.PNG", "d.png", "a.png"]);
        assert!(decode(&d.join("a.png")).is_none(), "a broken file is not a crash");
        fs::remove_dir_all(d).unwrap();
    }
    #[test]
    fn shots_new_file_is_told_at_once() {
        let d = dir();
        let (tx, rx) = mpsc::channel();
        let (w, ctx) = (d.clone(), Context::default());
        std::thread::spawn(move || watch(w, tx, ctx));
        assert!(matches!(rx.recv_timeout(Duration::from_secs(5)), Ok(Out::List(l)) if l.is_empty()));
        std::thread::sleep(Duration::from_millis(300));
        // As the game does it: written under another name, then there at once and complete.
        picture(64, 36).save_with_format(d.join(".t.tmp"), ImageFormat::Png).unwrap();
        let t = std::time::Instant::now();
        fs::hard_link(d.join(".t.tmp"), d.join("2026-12-27_10.24.08.png")).unwrap();
        assert!(matches!(rx.recv_timeout(Duration::from_secs(5)), Ok(Out::List(l)) if l.len() == 1));
        assert!(t.elapsed() < Duration::from_secs(1), "{:?}", t.elapsed());
        fs::remove_dir_all(d).unwrap();
    }
    #[test]
    fn shots_crop_hand_movements() {
        let was = [0.2, 0.2, 0.6, 0.6];
        let near = |a: [f32; 4], b: [f32; 4]| assert!(a.iter().zip(b).all(|(x, y)| (x - y).abs() < 1e-5), "{a:?} {b:?}");
        near(pulled(Grip::New, was, pos2(0.9, 0.1), pos2(0.5, 1.4)), [0.5, 0.1, 0.9, 1.]);
        near(pulled(Grip::Move, was, pos2(0., 0.), pos2(0.9, -0.9)), [0.6, 0., 1., 0.4]);
        near(pulled(Grip::Edge([1, 0]), was, pos2(0., 0.), pos2(0.1, 0.3)), [0.2, 0.2, 0.7, 0.6]);
        near(pulled(Grip::Edge([-1, -1]), was, pos2(0., 0.), pos2(0.5, 0.1)), [0.6, 0.3, 0.7, 0.6]);
        let r = Rect::from_min_max(pos2(100., 100.), pos2(200., 200.));
        assert!(grip(r, pos2(150., 150.)) == Grip::Move && grip(r, pos2(198., 103.)) == Grip::Edge([1, -1]) && grip(r, pos2(50., 150.)) == Grip::New);
        assert_eq!(part([0., 0., 1., 1.], 1920, 1080), [0, 0, 1920, 1080]);
        assert_eq!(part([1., 1., 1., 1.], 10, 10), [9, 9, 1, 1]);
    }
    #[test]
    fn shots_ask_again_for_what_was_skipped() {
        let (tx, rx) = mpsc::channel();
        let ctx = Context::default();
        let shot = |n: &str, bytes| Shot { path: n.into(), time: std::time::UNIX_EPOCH, bytes };
        let mut s = Shots { dir: None, line: Arc::default(), rx, list: vec![shot("a.png", 1), shot("b.png", 1)], thumbs: HashMap::new(), asked: HashSet::new(), bad: HashSet::new(), open: None, full: None, crop: None, grip: None, sure: false };
        // The large picture of the first one comes when the second is already open.
        s.asked.insert("a.full".into());
        s.look_at(Some("b.png".into()));
        tx.send(Out::Full("a.png".into(), Some((ColorImage::new([1, 1], Color32::WHITE), [1, 1])))).unwrap();
        s.tick(&ctx);
        assert!(s.full.is_none() && !s.asked.contains(Path::new("a.full")));
        // A file that could not be read and has changed since gets a new chance.
        s.bad.insert("a.png".into());
        tx.send(Out::List(vec![shot("a.png", 2), shot("b.png", 1)])).unwrap();
        s.tick(&ctx);
        assert!(s.bad.is_empty());
    }
    #[test]
    fn shots_captions() {
        assert_eq!(caption(Path::new("2026-12-27_10.24.08.png")), "27 Dec 2026, 10:24");
        assert_eq!(caption(Path::new("2026-12-27_10.24.08_crop2.png")), "27 Dec 2026, 10:24, cropped");
        assert_eq!(caption(Path::new("2026-13-27_10.24.08.png")), "2026-13-27_10.24.08");
        assert_eq!(caption(Path::new("ünusual-näme-thät-is-löng.png")), "ünusual-näme-thät-is-löng");
    }
}
