use anyhow::{Result, ensure};
use std::{
    collections::VecDeque,
    fs::{self, File},
    io::{Read, Seek, SeekFrom},
    os::windows::fs::MetadataExt,
    path::{Path, PathBuf},
    time::{Duration, Instant},
};
const READ_BYTES: usize = 32 * 1024;
const TAIL_BYTES: usize = 128 * 1024;
const MAX_LAG: u64 = 256 * 1024;
const MAX_LINE: usize = 8 * 1024;
const MAX_LINES: usize = 2048;
const REPARSE_POINT: u32 = 0x400;
struct Source {
    file: File,
    offset: u64,
    partial: Vec<u8>,
    skip: bool,
    truncated: bool,
}

impl Source {
    fn new(mut file: File) -> Result<Self> {
        let length = file.metadata()?.len();
        let offset = length.saturating_sub(TAIL_BYTES as u64);
        file.seek(SeekFrom::Start(offset))?;
        Ok(Self {
            file,
            offset,
            partial: Vec::new(),
            skip: offset != 0,
            truncated: false,
        })
    }

    fn complete_line(&mut self) -> Option<String> {
        let mut line = std::mem::take(&mut self.partial);
        let truncated = std::mem::take(&mut self.truncated);
        if self.skip {
            self.skip = false;
            return None;
        }
        if line.last() == Some(&b'\r') {
            line.pop();
        }
        // process.rs prefixes every game stdout/stderr record after redaction.
        if !line.starts_with(b"[stdout] ") && !line.starts_with(b"[stderr] ") {
            return None;
        }
        let mut value = String::from_utf8_lossy(&line).into_owned();
        if truncated {
            value.push_str(" … [line truncated]");
        }
        Some(value)
    }

    fn read_batch(&mut self, finished: bool) -> Result<(Vec<String>, bool, bool)> {
        let length = self.file.metadata()?.len();
        ensure!(length >= self.offset, "game log was truncated");
        let mut omitted = false;
        if length - self.offset > MAX_LAG {
            self.offset = length.saturating_sub(TAIL_BYTES as u64);
            self.file.seek(SeekFrom::Start(self.offset))?;
            self.partial.clear();
            self.skip = true;
            self.truncated = false;
            omitted = true;
        }
        let mut bytes = [0u8; READ_BYTES];
        let count = self.file.read(&mut bytes)?;
        self.offset += count as u64;
        let mut lines = Vec::new();
        for &byte in &bytes[..count] {
            if byte == b'\n' {
                if let Some(line) = self.complete_line() {
                    lines.push(line);
                }
            } else if !self.skip {
                if self.partial.len() < MAX_LINE {
                    self.partial.push(byte);
                } else {
                    self.truncated = true;
                }
            }
        }
        // Never decode an incomplete UTF-8 sequence at a read boundary.
        // A final unterminated record is safe to consume only after the child exits.
        let drained = finished && count == 0;
        if drained && !self.partial.is_empty() {
            if let Some(line) = self.complete_line() {
                lines.push(line);
            }
        }
        Ok((lines, omitted, drained))
    }
}

pub(super) struct GameConsole {
    data: PathBuf,
    source: Option<Source>,
    pub(super) history: VecDeque<String>,
    history_bytes: usize,

    finished: bool,
    omitted: bool,
    pub(super) status: &'static str,
    dirty: bool,
    last_poll: Option<Instant>,
}

impl GameConsole {
    pub(super) fn new(data: &Path) -> Self {
        Self {
            data: data.to_path_buf(),
            source: None,
            history: VecDeque::new(),
            history_bytes: 0,
            finished: false,
            omitted: false,
            status: "Waiting for Minecraft",
            dirty: true,
            last_poll: None,
        }
    }

    pub(super) fn reset(&mut self) {
        self.source = None;
        self.history.clear();
        self.history_bytes = 0;
        self.finished = false;
        self.omitted = false;
        self.status = "Waiting for Minecraft";
        self.dirty = true;
        self.last_poll = None;
    }

    pub(super) fn set_source(&mut self, path: &Path) -> Result<()> {
        // Caller must supply the exact path from its own game_spawned event.
        // No basename search, arbitrary user path, or fallback to launcher stderr.
        let canonical = dunce::canonicalize(path)?;
        let name = canonical
            .file_name()
            .and_then(|name| name.to_str())
            .unwrap_or("");
        let (base, prefix) = if name.starts_with("game-1710-") {
            (
                "gore-1710-layout-v1/home/Desktop/gore-client-1710/runtime/instances/gore-1710/game/launcher-logs",
                "game-1710-",
            )
        } else {
            ("instances/gore/launcher-logs", "game-")
        };
        let standard = self.data.join(base);
        let logs = if name.starts_with("game-1710-") && cfg!(feature = "gore-1710-celeritas-preview")
            && canonical.parent() == Some(self.data.join(base.replace("gore-1710-layout-v1","gore-1710-performance-018-v1")).as_path())
        {
            dunce::canonicalize(self.data.join(base.replace("gore-1710-layout-v1","gore-1710-performance-018-v1")))?
        } else { dunce::canonicalize(standard)? };
        ensure!(
            canonical.parent() == Some(logs.as_path()),
            "not a Minecraft game log"
        );
        let stem = name
            .strip_prefix(prefix)
            .and_then(|name| name.strip_suffix(".log"))
            .unwrap_or("");
        ensure!(
            !stem.is_empty() && stem.bytes().all(|byte| byte.is_ascii_alphanumeric()),
            "not a Minecraft game log"
        );
        let meta = fs::symlink_metadata(path)?;
        ensure!(
            meta.is_file() && meta.file_attributes() & REPARSE_POINT == 0,
            "game log is not a regular file"
        );
        let file = File::open(&canonical)?;
        let opened_meta = file.metadata()?;
        ensure!(
            opened_meta.is_file() && opened_meta.file_attributes() & REPARSE_POINT == 0,
            "game log is not a regular file"
        );
        let source = Source::new(file)?;
        self.reset();
        self.omitted = source.offset != 0;
        self.source = Some(source);
        self.status = "Minecraft running";
        Ok(())
    }

    pub(super) fn mark_finished(&mut self) {
        self.finished = true;
        if self.status != "Game log unavailable" {
            self.status = if self.source.is_some() {
                "Minecraft closed"
            } else {
                "No Minecraft game log"
            };
        }
        self.dirty = true;
        self.last_poll = None;
    }

    pub(super) fn mark_unavailable(&mut self) {
        self.source = None;
        self.status = "Game log unavailable";
        self.dirty = true;
        self.last_poll = None;
    }

    pub(super) fn pending_drain(&self) -> bool {
        self.finished && self.source.is_some()
    }

    pub(super) fn poll(&mut self) {
        // Bound the
        // disk and console update rate independently of those events.
        let now = Instant::now();
        if self
            .last_poll
            .is_some_and(|last| now.duration_since(last) < Duration::from_millis(150))
        {
            return;
        }
        self.last_poll = Some(now);
        let mut lines = Vec::new();
        if let Some(source) = &mut self.source {
            match source.read_batch(self.finished) {
                Ok((batch, omitted, drained)) => {
                    lines = batch;
                    self.omitted |= omitted;
                    self.dirty |= omitted;
                    if drained {
                        self.source = None;
                    }
                }
                Err(_) => self.mark_unavailable(),
            }
        }
        self.dirty |= !lines.is_empty();
        for line in &lines {
            self.history_bytes += line.len() + 1;
            self.history.push_back(line.clone());
            while self.history.len() > MAX_LINES || self.history_bytes > TAIL_BYTES {
                if let Some(removed) = self.history.pop_front() {
                    self.history_bytes -= removed.len() + 1;
                    self.omitted = true;
                } else {
                    break;
                }
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn either_game_log_but_no_launcher_log() {
        let dir = tempfile::tempdir().unwrap();
        let mut console = GameConsole::new(dir.path());
        for path in [
            "instances/gore/launcher-logs/game-Abc23.log",
            "gore-1710-layout-v1/home/Desktop/gore-client-1710/runtime/instances/gore-1710/game/launcher-logs/game-1710-Abc23.log",
            #[cfg(feature = "gore-1710-celeritas-preview")]
            "gore-1710-performance-018-v1/home/Desktop/gore-client-1710/runtime/instances/gore-1710/game/launcher-logs/game-1710-Preview123.log",
            "launcher-logs/play-Abc23.log",
        ] {
            let file = dir.path().join(path);
            fs::create_dir_all(file.parent().unwrap()).unwrap();
            fs::write(&file, "[stdout] hello\n").unwrap();
            assert_eq!(
                console.set_source(&file).is_ok(),
                !path.starts_with("launcher-logs")
            );
        }
    }
}

// Parent owns the session and the only game-log reader. The viewport contains
// no game/process handle and can close, move or minimize independently.
pub(super) mod detached {
    use super::super::{BACK, RED, SOFT, WHITE, bold, focus_ring, head, launcher_edge_drag, tint, toggle_launcher_size, window_buttons};
    const AMBER: Color32 = Color32::from_rgb(240, 185, 98);
    const PINK: Color32 = Color32::from_rgb(255, 128, 122);
    use super::GameConsole;
    use eframe::egui::{Context, *};
    use std::{
        path::Path,
        sync::{Arc, Mutex, MutexGuard},
    };

    #[derive(Clone)]
    pub(in super::super) struct WindowState(Arc<Mutex<Console>>);

    pub(in super::super) struct Console {
        pub(in super::super) log: GameConsole,
        open: bool,
        manual: bool,
        focus: bool,
        filter: String,
        severity: u8,
        jump: bool,
        /// The launcher's zoom when this window opened, so its first size does not depend on it.
        zoom: Option<f32>,
        copied: f64,
    }

    fn id() -> ViewportId {
        ViewportId::from_hash_of("gore.console.detached.v1")
    }

    fn builder(manual: bool, monitor: Option<Vec2>, zoom: f32) -> ViewportBuilder {
        let default = vec2(1000., 620.) / zoom;
        let available = monitor
            .map(|size| (size - vec2(48., 100.)).max(vec2(280., 160.)))
            .unwrap_or(default);
        ViewportBuilder::default()
            .with_title("Gore Client | Game console")
            .with_icon(super::super::gore_app_icon())
            .with_decorations(false)
            .with_resizable(true)
            .with_taskbar(true)
            .with_active(manual)
            .with_inner_size(default.min(available))
            .with_min_inner_size((vec2(560., 280.) / zoom).min(available))
            .with_clamp_size_to_monitor_size(true)
    }

    impl WindowState {
        pub(in super::super) fn new(data: &Path) -> Self {
            Self(Arc::new(Mutex::new(Console {
                log: GameConsole::new(data),
                open: false,
                manual: false,
                focus: false,
                filter: String::new(),
                severity: 0,
                jump: true,
                zoom: None,
                copied: -9.,
            })))
        }
        pub(in super::super) fn state(&self) -> MutexGuard<'_, Console> {
            self.0.lock().unwrap_or_else(|err| err.into_inner())
        }
        pub(in super::super) fn new_session(&self, auto_open: bool) {
            let mut state = self.state();
            state.log.reset();
            state.filter.clear();
            state.jump = true;
            // The preference decides automatic opening, not whether an
            // explicitly opened window should be forcibly closed.
            if auto_open && !state.open {
                state.open = true;
                state.manual = false;
                state.focus = false;
            }
        }
        /// Opens the window behind the game, without taking the focus.
        pub(in super::super) fn open_quietly(&self) {
            let mut state = self.state();
            if !state.open {
                (state.open, state.manual, state.focus) = (true, false, false);
            }
        }
        pub(in super::super) fn reveal(&self) {
            let mut state = self.state();
            state.focus = state.open;
            if !state.open {
                state.manual = true;
                state.open = true;
            }
        }
        pub(in super::super) fn show(&self, ctx: &Context) {
            let (manual, focus, changed, zoom) = {
                let mut state = self.state();
                if !state.open {
                    return;
                }
                (
                    state.manual,
                    std::mem::take(&mut state.focus),
                    std::mem::take(&mut state.log.dirty),
                    *state.zoom.get_or_insert(ctx.zoom_factor()),
                )
            };
            let window = self.clone();
            let viewport = builder(manual, ctx.input(|i| i.viewport().monitor_size), zoom);
            ctx.show_viewport_deferred(id(), viewport, move |ctx, class| {
                // Native eframe supports independent viewports. Never render
                // the console on the launcher if an integration embeds them.
                if class != ViewportClass::Deferred {
                    return;
                }
                let mut state = window.state();
                if ctx.input(|i| i.viewport().close_requested()) {
                    state.open = false;
                    state.focus = false;
                    state.zoom = None;
                    ctx.request_repaint_of(ViewportId::ROOT);
                } else if state.open {
                    state.paint(ctx);
                }
            });
            if focus {
                ctx.send_viewport_cmd_to(id(), ViewportCommand::Minimized(false));
                ctx.send_viewport_cmd_to(id(), ViewportCommand::Focus);
            } else if changed {
                ctx.request_repaint_of(id());
            }
        }
    }

    /// The lines to show with their level, and how many warnings and errors there are in all.
    fn filtered<'a>(log: &'a GameConsole, threshold: u8, query: &str) -> (Vec<(&'a str, u8)>, [usize; 3]) {
        let needle = query.trim().to_lowercase();
        let (mut last, mut count) = ([0u8; 2], [0; 3]);
        let rows = log.history
            .iter()
            .filter_map(|line| {
                let stderr = line.starts_with("[stderr] ");
                let previous = &mut last[usize::from(stderr)];
                let text = line.get(9..).unwrap_or(line).trim_start();
                let frame = ["at ", "Caused by:", "Suppressed:", "... "].iter().any(|p| text.starts_with(p));
                // `java.io.IOException: why` starts a trace, below its own log line or alone.
                let thrown = text.split(' ').next().is_some_and(|w| {
                    let w = w.trim_end_matches(':');
                    w.contains('.') && (w.ends_with("Exception") || w.ends_with("Error"))
                });
                let part = frame || text.is_empty() || (thrown && *previous > 0);
                let level = if part && *previous > 0 {
                    *previous
                } else if text.starts_with("WARNING: ") {
                    // Java's own notices come through stderr too.
                    1
                } else if thrown
                    || (stderr && !text.is_empty())
                    || text.contains("ERROR")
                    || text.contains("FATAL")
                    || text.contains("SEVERE")
                {
                    2
                } else if text.contains("WARN") {
                    1
                } else {
                    0
                };
                *previous = level;
                // A trace counts once, with the line it belongs to.
                count[level as usize] += usize::from(!part);
                (level >= threshold && (needle.is_empty() || line.to_lowercase().contains(&needle)))
                    .then_some((line.as_str(), level))
            })
            .collect();
        (rows, count)
    }
    fn bare(line: &str) -> &str {
        line.strip_prefix("[stdout] ").or_else(|| line.strip_prefix("[stderr] ")).unwrap_or(line)
    }
    /// Where the message starts after `[12:34:56] [Client thread/INFO]: `.
    fn message_at(line: &str) -> usize {
        if !line.starts_with('[') {
            return 0;
        }
        line.find("]: ").map_or(0, |n| if n < 90 { n + 3 } else { 0 })
    }
    /// Plain text you can press.
    fn word(ui: &Ui, id: &str, at: Pos2, align: Align2, name: &str, z: f32, can: bool, on: bool) -> Response {
        let text = ui.painter().layout_no_wrap(name.into(), bold(16. * z), Color32::PLACEHOLDER);
        let r = align.anchor_size(at, text.size());
        let res = ui.interact(r.expand2(vec2(9., 8.) * z), Id::new(("console", id)), if can { Sense::click() } else { Sense::hover() });
        res.widget_info(|| WidgetInfo::selected(WidgetType::Button, can, on, name));
        let color = if !can { tint(SOFT, 0.45) } else if on || res.hovered() { WHITE } else { SOFT };
        ui.painter().galley(r.min, text, color);
        if on {
            ui.painter().rect_filled(Rect::from_min_size(r.left_bottom() + vec2(0., 5. * z), vec2(r.width(), 2. * z)), 0, RED);
        }
        focus_ring(ui, &res);
        if can { res.on_hover_cursor(CursorIcon::PointingHand) } else { res }
    }

    impl Console {
        /// No animation in here: it only draws when the log or the mouse gives a reason to.
        fn paint(&mut self, ctx: &Context) {
            // The launcher's zoom follows its own window. This text stays the same size.
            let z = 1. / ctx.zoom_factor();
            CentralPanel::default().frame(Frame::new().fill(BACK)).show(ctx, |ui| {
                let full = ctx.screen_rect();
                let locked = ui.input(|i| i.viewport().maximized == Some(true));
                let bar = Rect::from_min_size(full.min, vec2(full.width(), 52. * z));
                let drag = ui.interact(bar, Id::new("console-title"), Sense::click_and_drag());
                let edge = ui.input(|i| i.pointer.press_origin().is_some_and(|p| !locked && !full.shrink(6.).contains(p)));
                if !edge && drag.double_clicked() {
                    toggle_launcher_size(ctx);
                } else if !edge && drag.drag_started() {
                    ctx.send_viewport_cmd(ViewportCommand::StartDrag);
                }
                let left = full.left() + 20. * z;
                let title = ui.painter().text(pos2(left, bar.center().y - 1. * z), Align2::LEFT_CENTER, "Console", head(29. * z), WHITE);
                let state = if self.log.omitted { format!("{}, showing the latest lines", self.log.status) } else { self.log.status.into() };
                ui.painter().text(pos2(title.right() + 14. * z, bar.center().y + 3. * z), Align2::LEFT_CENTER, state, FontId::proportional(15. * z), SOFT);
                window_buttons(ui, full, 26., z);

                let mid = bar.bottom() + 20. * z;
                let (_, count) = filtered(&self.log, 3, "");
                let mut x = left;
                for (n, name) in ["All", "Warnings", "Errors"].into_iter().enumerate() {
                    let name = if n > 0 && count[n] > 0 { format!("{name}  {}", count[n]) } else { name.into() };
                    let res = word(ui, ["all", "warnings", "errors"][n], pos2(x, mid), Align2::LEFT_CENTER, &name, z, true, self.severity == n as u8);
                    if res.clicked() {
                        self.severity = n as u8;
                        self.jump = true;
                    }
                    x = res.rect.right() + 13. * z;
                }
                let right = full.right() - 20. * z;
                let any = !self.log.history.is_empty();
                let clear = word(ui, "clear", pos2(right, mid), Align2::RIGHT_CENTER, "Clear", z, any, false);
                let clear = clear.on_hover_text("Clears this window. The log file stays.");
                let now = ui.input(|i| i.time);
                let fresh = now - self.copied < 1.2;
                // Room for the longer word, so nothing moves when it changes.
                let at = clear.rect.left() - 14. * z;
                let copy = word(ui, "copy", pos2(at, mid), Align2::RIGHT_CENTER, if fresh { "Copied" } else { "Copy" }, z, any, false);
                if fresh {
                    ctx.request_repaint_after(std::time::Duration::from_secs_f64(1.25 - (now - self.copied)));
                }
                let end = at - 72. * z;
                let find = Rect::from_min_max(pos2((end - 230. * z).max(x + 6. * z), mid - 15. * z), pos2(end, mid + 15. * z));
                let find = ui.put(find, TextEdit::singleline(&mut self.filter)
                    .char_limit(150).font(FontId::proportional(15. * z)).margin(vec2(9., 5.) * z)
                    .vertical_align(Align::Center).hint_text(RichText::new("Search").color(tint(SOFT, 0.7))));
                if ui.input_mut(|i| i.consume_key(Modifiers::CTRL, Key::F)) {
                    find.request_focus();
                }
                self.jump |= find.changed();

                let (rows, _) = filtered(&self.log, self.severity, &self.filter);
                if copy.clicked() && !rows.is_empty() {
                    ctx.copy_text(rows.iter().map(|(line, _)| bare(line)).collect::<Vec<_>>().join("\r\n"));
                    self.copied = now;
                    ctx.request_repaint();
                }
                let list = Rect::from_min_max(pos2(full.left(), mid + 24. * z), full.max - vec2(4., 4.) * z);
                ui.painter().hline(full.x_range(), list.top(), Stroke::new(1., Color32::from_rgb(48, 18, 20)));
                if rows.is_empty() {
                    let text = if any { "No lines match." } else if self.log.source.is_some() { "Nothing new yet." } else { "Nothing here yet. Start Minecraft and its log shows up here." };
                    ui.painter().text(list.center(), Align2::CENTER_CENTER, text, FontId::proportional(16. * z), SOFT);
                } else {
                    let latest = self.lines(ui, list, &rows, z);
                    self.jump = latest;
                }
                if clear.clicked() {
                    self.log.history.clear();
                    self.log.history_bytes = 0;
                    self.log.omitted = false;
                    ctx.request_repaint();
                }
                if !locked {
                    ui.painter().rect_stroke(full, 0, Stroke::new(1., Color32::from_rgb(74, 26, 28)), StrokeKind::Inside);
                }
            });
            launcher_edge_drag(ctx);
        }
        /// The log itself. True when "Latest" was pressed.
        fn lines(&self, ui: &mut Ui, list: Rect, rows: &[(&str, u8)], z: f32) -> bool {
            let font = FontId::monospace(13.5 * z);
            let (height, glyph) = ui.fonts(|f| (f.row_height(&font) + 4. * z, f.glyph_width(&font, 'M')));
            // Only visible rows are laid out, so the content width must not depend on
            // which rows are on screen: otherwise the horizontal bar toggles, the
            // viewport height changes, other rows become visible and the view shakes.
            let widest = rows.iter().map(|(line, _)| bare(line).chars().count()).max().unwrap_or(0);
            let start = 20. * z;
            let wide = (start + glyph * widest as f32 + 24. * z).max(list.width() - 20. * z);
            let out = ui.scope_builder(UiBuilder::new().max_rect(list.with_min_y(list.top() + 6. * z)), |ui| {
                ui.spacing_mut().item_spacing = Vec2::ZERO;
                let w = &mut ui.visuals_mut().widgets;
                (w.inactive.bg_fill, w.hovered.bg_fill, w.active.bg_fill) = (Color32::from_rgb(104, 28, 30), RED, RED);
                // Stays at the end while it is at the end; scrolling up lets go of it.
                let mut scroll = ScrollArea::both().auto_shrink(false).drag_to_scroll(false).stick_to_bottom(true)
                    .scroll_bar_visibility(scroll_area::ScrollBarVisibility::VisibleWhenNeeded);
                if self.jump {
                    scroll = scroll.vertical_scroll_offset(height * rows.len() as f32);
                }
                scroll.show_rows(ui, height, rows.len(), |ui, range| {
                    ui.set_min_width(wide);
                    for (line, level) in &rows[range] {
                        let (r, _) = ui.allocate_exact_size(vec2(wide, height), Sense::hover());
                        let color = [WHITE, AMBER, PINK][*level as usize];
                        if *level > 0 {
                            let bar = Rect::from_min_size(pos2(ui.clip_rect().left() + 1., r.top()), vec2(3. * z, height));
                            ui.painter().rect_filled(bar, 0, if *level == 2 { RED } else { AMBER });
                        }
                        let line = bare(line);
                        let (quiet, loud) = line.split_at(message_at(line));
                        let mut job = text::LayoutJob::default();
                        job.wrap.max_width = f32::INFINITY;
                        job.append(quiet, 0., TextFormat::simple(font.clone(), Color32::from_rgb(133, 112, 104)));
                        job.append(loud, 0., TextFormat::simple(font.clone(), color));
                        ui.put(r.with_min_x(r.left() + start), |ui: &mut Ui| {
                            ui.with_layout(Layout::left_to_right(Align::Center), |ui| ui.add(Label::new(job).selectable(true).extend())).inner
                        });
                    }
                })
            }).inner;
            let hidden = out.content_size.y - out.state.offset.y - out.inner_rect.height();
            if self.jump || hidden < height {
                return false;
            }
            // Over the text, in its own layer, so the log cannot take the click.
            let at = out.inner_rect.right_bottom() - vec2(14., 12.) * z;
            Area::new(Id::new("console-latest")).order(Order::Foreground).pivot(Align2::RIGHT_BOTTOM).fixed_pos(at).fade_in(false)
                .show(ui.ctx(), |ui| {
                    let text = ui.painter().layout_no_wrap("Latest".into(), bold(16. * z), WHITE);
                    let (r, res) = ui.allocate_exact_size(text.size() + vec2(28., 14.) * z, Sense::click());
                    res.widget_info(|| WidgetInfo::labeled(WidgetType::Button, true, "Latest"));
                    ui.painter().rect_filled(r, 0, if res.hovered() { RED } else { Color32::from_rgb(168, 13, 19) });
                    ui.painter().galley(r.center() - text.size() * 0.5, text, WHITE);
                    focus_ring(ui, &res);
                    if res.clicked() {
                        ui.ctx().request_repaint();
                    }
                    res.on_hover_cursor(CursorIcon::PointingHand).clicked()
                }).inner
        }
    }

    #[cfg(test)]
    mod tests {
        use super::*;

        /// The launcher's two named fonts, standing in for the real files.
        fn with_fonts() -> Context {
            let ctx = Context::default();
            let mut fonts = FontDefinitions::default();
            for name in ["head", "bold"] {
                fonts.families.insert(FontFamily::Name(name.into()), fonts.families[&FontFamily::Proportional].clone());
            }
            ctx.set_fonts(fonts);
            ctx
        }

        #[test]
        fn independent_native_child_has_our_frame_and_does_not_steal_focus_on_launch() {
            let ctx = Context::default();
            ctx.set_embed_viewports(false);
            let window = WindowState::new(Path::new("."));
            let run = || ctx.run(Default::default(), |ctx| window.show(ctx));
            assert!(!run().viewport_output.contains_key(&id()));
            window.new_session(false);
            assert!(!run().viewport_output.contains_key(&id()));
            window.new_session(true);
            let first = run();
            let child = &first.viewport_output[&id()];
            assert!(child.parent == ViewportId::ROOT && child.class == ViewportClass::Deferred);
            assert_eq!(child.builder.active, Some(false));
            assert_eq!(child.builder.decorations, Some(false));
            assert_eq!(child.builder.resizable, Some(true));
            assert_eq!(child.builder.taskbar, Some(true));
            assert_eq!(child.builder.inner_size, Some(vec2(1000., 620.)));
            assert_eq!(child.builder.position, None);
            assert!(child.commands.is_empty());
            let cb = child.viewport_ui_cb.clone().unwrap();
            window.reveal();
            let repeat = run();
            let commands = &repeat.viewport_output[&id()].commands;
            assert!(commands.iter().any(|c| matches!(c, ViewportCommand::Focus)));
            assert!(
                commands
                    .iter()
                    .any(|c| matches!(c, ViewportCommand::Minimized(false)))
            );
            assert!(run().viewport_output[&id()].commands.is_empty());
            let mut input = RawInput {
                viewport_id: id(),
                ..Default::default()
            };
            let info = input.viewports.entry(id()).or_default();
            info.parent = Some(ViewportId::ROOT);
            info.events.push(ViewportEvent::Close);
            let child_out = ctx.run(input, |c| cb(c));
            assert!(!window.state().open);
            assert!(
                !child_out.viewport_output[&ViewportId::ROOT]
                    .commands
                    .iter()
                    .any(|c| matches!(c, ViewportCommand::Close))
            );
            let _ = run();
            assert!(!run().viewport_output.contains_key(&id()));
            window.reveal();
            assert_eq!(run().viewport_output[&id()].builder.active, Some(true));
        }

        #[test]
        fn close_keeps_reader_live_and_filters_preserve_stack_frames() {
            let dir = tempfile::tempdir().unwrap();
            let path = dir
                .path()
                .join("instances/gore/launcher-logs/game-ABC12.log");
            std::fs::create_dir_all(path.parent().unwrap()).unwrap();
            std::fs::write(&path, b"[stdout] ERROR init\n[stderr] interleave\n[stdout] \tat example.test\n[stdout] INFO online\n[stdout] WARN rate\nnot a game line\n").unwrap();
            let window = WindowState::new(dir.path());
            {
                let mut state = window.state();
                state.log.set_source(&path).unwrap();
                state.log.poll();
                assert_eq!(filtered(&state.log, 0, "").0.len(), 5);
                assert_eq!(filtered(&state.log, 2, "").0.len(), 3);
                assert_eq!(filtered(&state.log, 1, "").0.len(), 4);
                assert_eq!(filtered(&state.log, 2, "EXAMPLE").0.len(), 1);
                // Two errors and one warning; the stack frame is part of the first error.
                assert_eq!(filtered(&state.log, 0, "").1, [1, 1, 2]);
                assert!(state.log.source.is_some());
                assert!(!state.open);
            }
            window.reveal();
            let ctx = with_fonts();
            ctx.set_embed_viewports(false);
            let out = ctx.run(Default::default(), |c| window.show(c));
            let cb = out.viewport_output[&id()].viewport_ui_cb.clone().unwrap();
            let mut input = RawInput {
                viewport_id: id(),
                ..Default::default()
            };
            input.viewports.entry(id()).or_default().parent = Some(ViewportId::ROOT);
            input.screen_rect = Some(Rect::from_min_size(Pos2::ZERO, vec2(420., 280.)));
            let child = ctx.run(input, |c| cb(c));
            assert!(!child.shapes.is_empty());
            window.new_session(false);
            let state = window.state();
            assert!(state.open && state.log.history.is_empty() && state.log.source.is_none());
        }

        #[test]
        fn java_notices_are_warnings_and_a_trace_is_one_error() {
            let mut log = GameConsole::new(Path::new("."));
            log.history.extend([
                "[stderr] WARNING: Use --enable-native-access",
                "[stderr] ",
                "[stdout] [12:00:00] [main/INFO]: fine",
                "[stdout] [12:00:01] [main/ERROR]: Could not load",
                "[stdout] java.io.IOException: gone",
                "[stdout] \tat a.B.c(B.java:1)",
                "[stdout] [12:00:02] [main/INFO]: fine",
                "[stdout] java.lang.IllegalStateException: alone",
                "[stdout] \tat a.B.c(B.java:2)",
            ].map(String::from));
            let (rows, count) = filtered(&log, 0, "");
            assert_eq!(rows.iter().map(|r| r.1).collect::<Vec<_>>(), [1, 1, 0, 2, 2, 2, 0, 2, 2]);
            assert_eq!(count, [2, 1, 2]);
        }

        #[test]
        fn scrolling_up_lets_go_and_latest_goes_back() {
            let ctx = with_fonts();
            let window = WindowState::new(Path::new("."));
            let mut state = window.state();
            state.log.history.extend((0..300).map(|n| format!("[stdout] line {n}")));
            let size = vec2(1000., 620.);
            let time = std::cell::Cell::new(0.);
            // The text of the frame that is shown, after `events` had time to work.
            let mut run = |events: Vec<Event>| {
                let mut shown = String::new();
                for n in 0..40 {
                    time.set(time.get() + 0.02);
                    let events = if n == 0 { events.clone() } else { vec![] };
                    let input = RawInput { screen_rect: Some(Rect::from_min_size(Pos2::ZERO, size)), time: Some(time.get()), events, ..Default::default() };
                    let out = ctx.run(input, |c| state.paint(c));
                    shown = out.shapes.iter().filter_map(|s| match &s.shape { Shape::Text(t) => Some(format!("<{}>", t.galley.text())), _ => None }).collect();
                }
                shown
            };
            let first = run(vec![]);
            assert!(first.contains("<line 299>") && !first.contains("<Latest>"), "{first}");
            let at = pos2(400., 300.);
            let up = run(vec![Event::PointerMoved(at), Event::MouseWheel { unit: MouseWheelUnit::Point, delta: vec2(0., 900.), modifiers: Modifiers::NONE }]);
            assert!(!up.contains("<line 299>") && up.contains("<Latest>"), "{up}");
            let pos = pos2(935., 572.);
            let press = |pressed| Event::PointerButton { pos, button: PointerButton::Primary, pressed, modifiers: Modifiers::NONE };
            let back = run(vec![Event::PointerMoved(pos), press(true), press(false)]);
            assert!(back.contains("<line 299>") && !back.contains("<Latest>"), "{back}");
        }

        #[test]
        fn the_message_starts_after_time_and_thread() {
            for (line, message) in [
                ("[12:00:01] [Client thread/INFO]: Setting user: A", "Setting user: A"),
                ("java.lang.Error: [x]: y", "java.lang.Error: [x]: y"),
                ("[é", "[é"),
                ("", ""),
            ] {
                assert_eq!(&line[message_at(line)..], message);
            }
        }

        #[test]
        fn small_displays_do_not_depend_on_launcher_dimensions() {
            let small = builder(false, Some(vec2(800., 600.)), 1.);
            let size = small.inner_size.unwrap();
            assert!(size.x < 800. && size.y < 600.);
            assert!(small.min_inner_size.unwrap().x <= size.x);
            assert!(small.min_inner_size.unwrap().y <= size.y);
        }
    }
}
