// Look and controls of the Blood slide launcher. Included by native.rs.
const FANG: [(f32, f32); 3] = [(-4.5, -4.), (4.5, -4.), (0.5, 5.)];
const DEEP: Color32 = Color32::from_rgb(168, 13, 19);

fn head(size: f32) -> FontId {
    FontId::new(size, FontFamily::Name("head".into()))
}
fn tint(c: Color32, k: f32) -> Color32 {
    c.gamma_multiply(k.clamp(0., 1.))
}
fn blend(a: Color32, b: Color32, k: f32) -> Color32 {
    a.lerp_to_gamma(b, k.clamp(0., 1.))
}
/// Fast start, soft landing.
fn ease(ui: &Ui, id: Id, on: bool, time: f32) -> f32 {
    ui.ctx().animate_bool_with_time_and_easing(id, on, time, emath::easing::cubic_out)
}
/// The site's cut line: thick on one side, sharp on the other. `k` draws it from the left.
fn blade(p: &Painter, r: Rect, color: Color32, k: f32) {
    if k > 0.001 {
        let at = |x: f32, y: f32| pos2(r.left() + r.width() * x * k, r.top() + r.height() * y);
        p.add(Shape::convex_polygon(vec![at(0., 0.3), at(1., 0.48), at(0.3, 1.)], color, Stroke::NONE));
    }
}
fn fang(p: &Painter, at: Pos2, color: Color32, flip: f32) {
    let pts = FANG.iter().map(|(x, y)| at + vec2(*x, y * (1. - 2. * flip))).collect();
    p.add(Shape::convex_polygon(pts, color, Stroke::NONE));
}
fn focus_ring(ui: &Ui, r: &Response) {
    if r.has_focus() {
        ui.painter().rect_stroke(r.rect.expand(3.), 0, Stroke::new(1.5, WHITE), StrokeKind::Outside);
    }
}

fn button(ui: &mut Ui, name: &str, primary: bool) -> Response {
    let text = ui.painter().layout_no_wrap(name.into(), bold(16.), Color32::PLACEHOLDER);
    let (r, res) = ui.allocate_exact_size(vec2(text.size().x + 30., 34.), Sense::click());
    let res = res.on_hover_cursor(CursorIcon::PointingHand);
    res.widget_info(|| WidgetInfo::labeled(WidgetType::Button, ui.is_enabled(), name));
    let hot = ease(ui, res.id.with("hot"), res.hovered(), 0.14);
    let r = if res.is_pointer_button_down_on() { r.shrink2(vec2(r.width() * 0.015, 0.7)) } else { r };
    let p = ui.painter();
    if primary {
        p.rect_filled(r, 0, blend(DEEP, RED, hot));
    } else {
        p.rect_filled(r, 0, blend(PANEL, Color32::from_rgb(60, 24, 25), hot));
        let line = Rect::from_min_max(pos2(r.left(), r.bottom() - 4.), r.max);
        blade(p, line, Color32::from_rgb(92, 21, 24), 1.);
        blade(p, line, RED, hot);
    }
    p.galley(r.center() - text.size() * 0.5, text, WHITE);
    focus_ring(ui, &res);
    res
}
fn tab(ui: &mut Ui, on: bool, name: &str) -> Response {
    let text = ui.painter().layout_no_wrap(name.into(), head(22.), Color32::PLACEHOLDER);
    let (r, res) = ui.allocate_exact_size(vec2(text.size().x + 6., 34.), Sense::click());
    let res = res.on_hover_cursor(CursorIcon::PointingHand);
    res.widget_info(|| WidgetInfo::selected(WidgetType::SelectableLabel, ui.is_enabled(), on, name));
    let hot = ease(ui, res.id.with("hot"), res.hovered() || on, 0.14);
    let k = ease(ui, res.id.with("on"), on, 0.2);
    ui.painter().galley(pos2(r.left() + 3., r.center().y - text.size().y * 0.5 - 2.), text, blend(SOFT, WHITE, hot));
    blade(ui.painter(), Rect::from_min_max(pos2(r.left(), r.bottom() - 6.), r.max), RED, k);
    focus_ring(ui, &res);
    res
}
/// A square that fills with red.
fn switch(ui: &mut Ui, on: &mut bool, name: &str) -> Response {
    let text = ui.painter().layout(name.into(), FontId::proportional(17.), Color32::PLACEHOLDER, (ui.available_width() - 34.).max(80.));
    let (r, mut res) = ui.allocate_exact_size(vec2(text.size().x + 32., text.size().y.max(26.)), Sense::click());
    if res.clicked() {
        *on = !*on;
        res.mark_changed();
    }
    res.widget_info(|| WidgetInfo::selected(WidgetType::Checkbox, ui.is_enabled(), *on, name));
    let (hot, k) = (ease(ui, res.id.with("hot"), res.hovered(), 0.14), ease(ui, res.id.with("on"), *on, 0.16));
    let b = Rect::from_center_size(pos2(r.left() + 10., r.center().y), Vec2::splat(18.));
    let p = ui.painter();
    p.rect_filled(b, 0, PANEL);
    if k > 0. {
        p.rect_filled(Rect::from_center_size(b.center(), Vec2::splat(6. + 7. * k)), 0, tint(RED, k));
    }
    p.rect_stroke(b, 0, Stroke::new(1.5, blend(SOFT, WHITE, hot.max(k))), StrokeKind::Inside);
    p.galley(pos2(r.left() + 30., r.center().y - text.size().y * 0.5), text, blend(SOFT, WHITE, hot.max(k)));
    focus_ring(ui, &res);
    res.on_hover_cursor(CursorIcon::PointingHand)
}

/// Minimise, size and close, for this window. `k` keeps them the same size in the console at any launcher zoom.
fn window_buttons(ui: &Ui, full: Rect, y: f32, k: f32) {
    let (fullscreen, maximized) = ui.input(|i| (i.viewport().fullscreen == Some(true), i.viewport().maximized == Some(true)));
    let root = ui.ctx().viewport_id() == ViewportId::ROOT;
    for i in 0..3 {
        let r = Rect::from_center_size(pos2(full.right() - (31.5 + 37. * i as f32) * k, full.top() + y * k), Vec2::splat(36. * k));
        let tip = match i {
            0 => "Close",
            1 if !root => if maximized { "Restore window" } else { "Maximize" },
            1 if fullscreen => "Exit fullscreen (F11 or Esc)",
            1 if maximized => "Restore window (F11 for fullscreen)",
            1 => "Maximize (F11 for fullscreen)",
            _ => "Minimize",
        };
        let res = ui.interact(r, Id::new(("sys", i)), Sense::click()).on_hover_cursor(CursorIcon::PointingHand);
        res.widget_info(|| WidgetInfo::labeled(WidgetType::Button, true, tip));
        let line = Stroke::new(1.7 * k, if res.hovered() { Color32::from_rgb(255, 59, 50) } else { WHITE });
        let g = Rect::from_center_size(r.center(), Vec2::splat(12. * k));
        let p = ui.painter();
        match i {
            0 => {
                p.line_segment([g.left_top(), g.right_bottom()], line);
                p.line_segment([g.right_top(), g.left_bottom()], line);
            }
            1 if fullscreen || maximized => {
                p.rect_stroke(Rect::from_min_size(g.min + vec2(0., 3. * k), Vec2::splat(9. * k)), 0, line, StrokeKind::Middle);
                p.line_segment([g.min + vec2(3. * k, 0.), g.right_top()], line);
                p.line_segment([g.right_top(), g.right_bottom() - vec2(0., 3. * k)], line);
            }
            1 => { p.rect_stroke(g, 0, line, StrokeKind::Middle); }
            _ => { p.line_segment([g.left_bottom() - vec2(0., 5. * k), g.right_bottom() - vec2(0., 5. * k)], line); }
        }
        focus_ring(ui, &res);
        if res.on_hover_text(tip).clicked() {
            match i {
                0 => ui.ctx().send_viewport_cmd(ViewportCommand::Close),
                1 => toggle_launcher_size(ui.ctx()),
                _ => ui.ctx().send_viewport_cmd(ViewportCommand::Minimized(true)),
            }
        }
    }
}
/// Two choices side by side. A bone label slides under the chosen one, front edge first, and
/// the text changes colour exactly where the label is. Returns the side that was clicked.
fn pair(ui: &Ui, id: &str, r: Rect, names: [&str; 2], second: bool, can: bool) -> Option<bool> {
    let ink = Color32::from_rgb(42, 16, 18);
    let t = ui.ctx().animate_bool_with_time(Id::new(id), second, 0.2);
    let half = r.width() * 0.5;
    let mark = Rect::from_min_max(
        pos2(r.left() + half * t.powf(1.8), r.top()),
        pos2(r.left() + half * (2. - (1. - t).powf(1.8)), r.bottom()),
    ).shrink(3.);
    ui.painter().rect_filled(r, 0, Color32::from_rgba_unmultiplied(11, 7, 9, 200));
    let mut hit = None;
    let cells = [false, true].map(|side| {
        let c = Rect::from_min_size(r.min + vec2(if side { half } else { 0. }, 0.), vec2(half, r.height()));
        let name = names[side as usize];
        let res = ui.interact(c, Id::new((id, side)), if can { Sense::click() } else { Sense::hover() })
            .on_hover_cursor(if can { CursorIcon::PointingHand } else { CursorIcon::Default });
        res.widget_info(|| WidgetInfo::selected(WidgetType::RadioButton, can, side == second, name));
        let hot = ease(ui, res.id.with("hot"), res.hovered() && can, 0.12);
        let text = ui.painter().layout_no_wrap(name.into(), head(21.), Color32::PLACEHOLDER);
        let at = c.center() - text.size() * 0.5 - vec2(0., 1.);
        ui.painter().galley(at, text.clone(), blend(SOFT, WHITE, hot));
        if res.clicked() && side != second {
            hit = Some(side);
        }
        (at, text, res)
    });
    ui.painter().rect_filled(mark, 0, Color32::from_rgb(233, 228, 216));
    let on = ui.painter().with_clip_rect(mark.intersect(ui.clip_rect()));
    for (at, text, res) in cells {
        on.galley(at, text, ink);
        focus_ring(ui, &res);
    }
    ui.painter().rect_stroke(r, 0, Stroke::new(1., Color32::from_rgba_unmultiplied(230, 240, 240, 90)), StrokeKind::Inside);
    hit
}

const CELL: f32 = 0.25;
/// One cell of icons.png, turned around `about` (in the icon's own 34 unit grid).
fn icon(p: &Painter, tex: &TextureHandle, cell: usize, r: Rect, color: Color32, angle: f32, about: Pos2, shift: Vec2) {
    let k = r.width() / 34.;
    let mut m = Mesh::with_texture(tex.id());
    let uv = Rect::from_min_max(pos2(cell as f32 * CELL, 0.), pos2((cell + 1) as f32 * CELL, 1.));
    m.add_rect_with_uv(r, uv, color);
    m.rotate(emath::Rot2::from_angle(angle), r.min + about.to_vec2() * k);
    m.translate(shift * k);
    p.add(m);
}
/// A framed picture. The sun rises and turns red.
fn picture_icon(p: &Painter, r: Rect, hot: f32, color: Color32) {
    let k = r.width() / 34.;
    let at = |x: f32, y: f32| r.min + vec2(x, y) * k;
    p.circle_filled(at(12., 15. - 2.5 * hot), 2.6 * k, blend(color, RED, hot));
    let line = Stroke::new(2.2 * k, color);
    p.add(Shape::line(vec![at(4., 25.), at(13., 17.5), at(18., 22.), at(23., 15.), at(30., 23.5)], line));
    p.rect_stroke(Rect::from_min_max(at(3., 6.), at(31., 28.)), 0, line, StrokeKind::Inside);
}
/// What is in the vial. `hot` raises it.
fn vial_blood(p: &Painter, r: Rect, hot: f32, t: f32, color: Color32) {
    let k = r.width() / 34.;
    let y = 25. - 8. * hot;
    let tip = (0.7 + 1.1 * hot) * (t * 3.1).sin();
    let half = |y: f32| if y >= 20. { 10. } else { 3. + (y - 14.).max(0.) / 6. * 7. };
    let mut v = vec![(17. - half(y), y - tip), (17. + half(y), y + tip)];
    if y < 20. {
        v.push((27., 20.));
    }
    v.extend([(27., 31.), (7., 31.)]);
    if y < 20. {
        v.push((7., 20.));
    }
    p.add(Shape::convex_polygon(v.into_iter().map(|(x, y)| r.min + vec2(x, y) * k).collect(), color, Stroke::NONE));
}

/// Two rows of the plain Minecraft face, for when no skin is known yet.
fn plain_face(ctx: &Context) -> TextureHandle {
    let rows = ["22222222", "22222222", "21111112", "11111111", "13411431", "11155111", "11566511", "11666611"];
    let inks = [0, 0xb48365, 0x33210f, 0xffffff, 0x4b3f8a, 0x9c6349, 0x6a4030u32];
    let px = rows.iter().flat_map(|r| r.bytes()).map(|b| {
        let c = inks[(b - b'0') as usize];
        Color32::from_rgb((c >> 16) as u8, (c >> 8) as u8, c as u8)
    }).collect();
    ctx.load_texture("plain-face", ColorImage { size: [8, 8], pixels: px }, TextureOptions::NEAREST)
}

#[derive(Clone, Copy, PartialEq)]
enum Menu {
    Account,
}
struct Pick {
    text: String,
    on: bool,
}

/// How often the scene is drawn again. Everything it does not need is time the game or the battery keeps.
#[derive(Clone, Copy, PartialEq, Debug)]
enum Pace {
    Every,
    After(f32),
    Still,
}
struct Moment {
    minimized: bool,
    focused: bool,
    game: bool,
    lively: bool,
    home: bool,
    calm: bool,
    /// Seconds one screen refresh takes.
    refresh: f32,
}
fn pace(m: &Moment) -> Pace {
    if m.minimized || (m.game && !m.focused && !m.lively) {
        return Pace::Still;
    }
    if m.lively {
        return Pace::Every;
    }
    if m.calm {
        return Pace::Still;
    }
    if !m.focused || !m.home {
        return Pace::After(1. / 30.);
    }
    // Slow drifting at rest: every second refresh on fast screens, every refresh on 60 Hz.
    if m.refresh < 0.0105 { Pace::After(m.refresh * 1.5) } else { Pace::Every }
}
#[cfg(test)]
#[test]
fn quiet_when_nobody_looks() {
    let base = || Moment { minimized: false, focused: true, game: false, lively: false, home: true, calm: false, refresh: 1. / 60. };
    assert_eq!(pace(&base()), Pace::Every);
    assert_eq!(pace(&Moment { refresh: 1. / 144., ..base() }), Pace::After(1.5 / 144.));
    assert_eq!(pace(&Moment { focused: false, ..base() }), Pace::After(1. / 30.));
    assert_eq!(pace(&Moment { focused: false, game: true, ..base() }), Pace::Still);
    assert_eq!(pace(&Moment { minimized: true, lively: true, ..base() }), Pace::Still);
    assert_eq!(pace(&Moment { calm: true, ..base() }), Pace::Still);
    assert_eq!(pace(&Moment { calm: true, lively: true, ..base() }), Pace::Every);
}

fn animations_off() -> bool {
    use windows_sys::Win32::UI::WindowsAndMessaging::{SPI_GETCLIENTAREAANIMATION, SystemParametersInfoW};
    let mut on = 1i32;
    unsafe { SystemParametersInfoW(SPI_GETCLIENTAREAANIMATION, 0, (&raw mut on).cast(), 0) != 0 && on == 0 }
}

/// Largest interface scale, in steps so text is not redrawn for every pixel of a resize,
/// at which the whole picture still fits.
fn zoom_for(w: f32, h: f32) -> f32 {
    ((w / slide::W).min(h / slide::H) * 20. + 0.01).floor().clamp(12., 32.) / 20.
}
#[cfg(test)]
#[test]
fn picture_always_fits() {
    for (w, h) in [(1090., 668.), (904., 576.), (1920., 1080.), (1366., 768.), (2560., 1080.), (820., 1000.)] {
        let z = zoom_for(w, h);
        assert!(w / z >= slide::W - 1. && h / z >= slide::H - 1., "{w} {h} {z}");
    }
    assert_eq!(zoom_for(1090., 668.), 1.);
}

impl Launcher {
    fn go(&mut self, page: Page) {
        self.page = page;
        self.forget = None;
        self.menu = None;
        self.shots.leave();
        if self.idle() {
            self.status.clear();
        }
        match page {
            Page::Mods => self.refresh(),
            Page::Accounts => self.accounts(),
            _ => {}
        }
    }
    fn pick_version(&mut self, v: GameVersion, mods: bool) {
        if self.choice == v && self.modes.enabled(v) == mods {
            return;
        }
        if self.modes.set(&self.data, v, mods).is_err() {
            self.status = "Could not save launch mode.".into();
            return;
        }
        self.status.clear();
        if self.choice != v {
            self.choice = v;
            self.category = 0;
            self.forge_search = false;
            self.mod_plan = None;
            self.hits.clear();
            self.loaded = false;
            self.query.clear();
            self.refresh();
        }
    }
    fn player(&self) -> Option<&str> {
        let id = self.selected.as_ref()?;
        self.players.iter().find(|p| &p.0 == id).map(|p| p.1.as_str())
    }

    /// Everything around the pages: drag area, icons on the left, account and window buttons.
    fn chrome(&mut self, ui: &mut Ui, full: Rect, shown: f32) {
        let (fullscreen, maximized) = ui.input(|i| (i.viewport().fullscreen == Some(true), i.viewport().maximized == Some(true)));
        let bar = Rect::from_min_max(full.min, pos2(full.right(), full.top() + 72.));
        let drag = ui.interact(bar, Id::new("title"), Sense::click_and_drag());
        let edge = ui.input(|i| i.pointer.press_origin().is_some_and(|p| resize_hit(i.screen_rect(), p, fullscreen || maximized).is_some()));
        if !edge && drag.double_clicked() {
            toggle_launcher_size(ui.ctx());
        }
        if !fullscreen && !edge && drag.drag_started() {
            ui.ctx().send_viewport_cmd(ViewportCommand::StartDrag);
        }
        let t = self.time;
        let usable = shown > 0.6;
        ui.scope(|ui| {
            ui.set_opacity(shown);
            for (i, (name, page)) in [("Home", Page::Home), ("Mods", Page::Mods), ("Shots", Page::Shots), ("Settings", Page::Settings)].into_iter().enumerate() {
                let r = Rect::from_min_size(full.min + vec2(0., 186. + i as f32 * 98.), vec2(92., 80.));
                let res = ui.interact(r, Id::new(("nav", i)), if usable { Sense::click() } else { Sense::hover() })
                    .on_hover_cursor(CursorIcon::PointingHand);
                res.widget_info(|| WidgetInfo::selected(WidgetType::Button, true, self.page == page, name));
                let on = self.page == page;
                let hot = ease(ui, res.id.with("hot"), res.hovered(), if i == 3 { 0.7 } else { 0.3 });
                let color = blend(SOFT, WHITE, if on { 1. } else { hot * 1.5 });
                let mark = ease(ui, res.id.with("on"), on, 0.22);
                if mark > 0. {
                    let c = pos2(r.left() - 11. * (1. - mark), r.top() + 36.);
                    for s in [-1., 1.] {
                        ui.painter().add(Shape::convex_polygon(vec![c + vec2(2.4, 0.), c + vec2(0., 22. * s), c + vec2(11., 0.)], tint(RED, mark), Stroke::NONE));
                    }
                }
                let lift = if res.is_pointer_button_down_on() { 0.96 } else { 1. };
                let b = Rect::from_center_size(pos2(r.center().x, r.top() + 26.), Vec2::splat(34. * lift));
                let (p, tex, mid) = (ui.painter(), &self.icons_tex, pos2(17., 17.));
                match i {
                    0 => {
                        // The red inside only shows once the lid moves.
                        icon(p, tex, 0, b.shrink(0.5), tint(Color32::from_rgb(184, 15, 22), hot * 5.), 0., mid, Vec2::ZERO);
                        icon(p, tex, 1, b, color, 0.227 * hot, pos2(17., 30.), vec2(6., 1.) * hot);
                    }
                    1 => {
                        vial_blood(p, b, hot, t, Color32::from_rgb(184, 15, 22));
                        icon(p, tex, 2, b, color, 0., mid, Vec2::ZERO);
                    }
                    2 => picture_icon(p, b, hot, color),
                    _ => icon(p, tex, 3, b, color, 4.19 * hot, mid, Vec2::ZERO),
                }
                p.text(pos2(r.center().x, r.top() + 60.), Align2::CENTER_CENTER, name, head(21.), color);
                focus_ring(ui, &res);
                if res.clicked() {
                    self.go(page);
                }
            }
            let build = if cfg!(feature = "gore-slide-preview") { concat!(env!("CARGO_PKG_VERSION"), " test") } else { concat!("Beta ", env!("CARGO_PKG_VERSION")) };
            // The version opens the changelog on the website.
            let r = Rect::from_center_size(pos2(full.left() + 46., full.bottom() - 46.5), vec2(84., 46.));
            let res = ui.interact(r, Id::new("changelog"), if usable { Sense::click() } else { Sense::hover() }).on_hover_cursor(CursorIcon::PointingHand);
            // While an update is waiting, the same place installs it.
            let newer = self.newer();
            let word = if newer.is_some() { "Update" } else { "Changelog" };
            res.widget_info(|| WidgetInfo::labeled(WidgetType::Button, true, word));
            let hot = ease(ui, res.id.with("hot"), res.hovered(), 0.15);
            let color = if newer.is_some() { WHITE } else { blend(SOFT, WHITE, hot) };
            if newer.is_some() {
                ui.painter().rect_filled(r, 0, blend(DEEP, RED, hot));
            }
            ui.painter().text(r.center() - vec2(0., 9.), Align2::CENTER_CENTER, newer.as_deref().unwrap_or(build), FontId::proportional(14.), color);
            ui.painter().text(r.center() + vec2(0., 10.), Align2::CENTER_CENTER, word, FontId::proportional(14.), color);
            focus_ring(ui, &res);
            if res.clicked() {
                if newer.is_some() {
                    self.update_now(ui.ctx());
                } else {
                    self.changelog();
                }
            }
            self.account_button(ui, full, usable);
        });
        window_buttons(ui, full, 34.5, 1.);
    }
    fn account_button(&mut self, ui: &mut Ui, full: Rect, usable: bool) {
        let name = self.player().unwrap_or("Add account").to_owned();
        let text = ui.painter().layout_no_wrap(name.clone(), bold(17.), Color32::PLACEHOLDER);
        let wide = 32. + 11. + text.size().x + 11. + 9.;
        let r = Rect::from_min_size(pos2(full.right() - 158. - wide, full.top() + 18.), vec2(wide, 36.));
        let res = ui.interact(r.expand(4.), Id::new("account"), if usable { Sense::click() } else { Sense::hover() }).on_hover_cursor(CursorIcon::PointingHand);
        res.widget_info(|| WidgetInfo::labeled(WidgetType::Button, true, &name));
        let open = self.menu == Some(Menu::Account);
        let color = blend(WHITE, Color32::WHITE, if res.hovered() { 1. } else { 0. });
        let face = self.face.texture().unwrap_or(&self.plain_face);
        let b = Rect::from_center_size(pos2(r.left() + 16., r.center().y), Vec2::splat(32.));
        ui.painter().image(face.id(), b, Rect::from_min_max(Pos2::ZERO, pos2(1., 1.)), Color32::WHITE);
        ui.painter().galley(pos2(r.left() + 43., r.center().y - text.size().y * 0.5 + 1.5), text, color);
        if !self.players.is_empty() {
            fang(ui.painter(), pos2(r.right() - 4.5, r.center().y), color, ease(ui, res.id.with("open"), open, 0.18));
        }
        focus_ring(ui, &res);
        if res.clicked() {
            if self.players.is_empty() {
                self.go(Page::Accounts);
            } else {
                self.menu = (!open).then_some(Menu::Account);
            }
        }
        let rows = self.players.iter().map(|(id, n)| Pick { text: n.clone(), on: self.selected.as_ref() == Some(id) })
            .chain([Pick { text: "Manage accounts".into(), on: false }]).collect::<Vec<_>>();
        if let Some(n) = self.drop_menu(ui, Menu::Account, pos2(r.center().x, r.bottom() + 10.), &rows, res.rect) {
            if let Some((id, _)) = self.players.get(n).cloned() {
                if !self.idle() {
                    self.status = "Close the game before you change account.".into();
                } else if crate::auth::select_account(&self.data, &id).is_ok() {
                    self.accounts();
                } else {
                    self.status = "Could not select account.".into();
                }
            } else {
                self.go(Page::Accounts);
            }
        }
    }
    /// A list that drops from its button. Returns the row that was clicked.
    fn drop_menu(&mut self, ui: &Ui, which: Menu, top: Pos2, rows: &[Pick], owner: Rect) -> Option<usize> {
        let open = self.menu == Some(which);
        let k = ease(ui, Id::new(("menu", which as u8)), open, 0.16);
        if k <= 0. {
            return None;
        }
        let mut hit = None;
        let size = vec2(214., rows.len() as f32 * 38. + 16.);
        let area = Area::new(Id::new(("menu-area", which as u8))).order(Order::Foreground).interactable(open)
            .fixed_pos(top - vec2(size.x * 0.5, -6. * (1. - k))).constrain(true).fade_in(false)
            .show(ui.ctx(), |ui| {
                ui.set_opacity(k);
                let (r, _) = ui.allocate_exact_size(size, Sense::click());
                ui.painter().rect_filled(r, 0, Color32::from_rgb(13, 5, 6));
                ui.painter().add(Shape::convex_polygon(vec![pos2(r.center().x - 8., r.top()), pos2(r.center().x, r.top() - 7.), pos2(r.center().x + 8., r.top())], Color32::from_rgb(13, 5, 6), Stroke::NONE));
                ui.painter().rect_filled(Rect::from_min_max(pos2(r.left(), r.bottom() - 3.), r.max), 0, RED);
                for (n, row) in rows.iter().enumerate() {
                    let b = Rect::from_min_size(r.min + vec2(0., 7. + n as f32 * 38.), vec2(size.x, 38.));
                    let res = ui.interact(b, ui.id().with(n), Sense::click()).on_hover_cursor(CursorIcon::PointingHand);
                    res.widget_info(|| WidgetInfo::selected(WidgetType::SelectableLabel, true, row.on, &row.text));
                    let hot = ease(ui, res.id.with("hot"), res.hovered() || row.on, 0.12);
                    let mut job = text::LayoutJob::simple_singleline(row.text.clone(), head(22.), Color32::PLACEHOLDER);
                    job.wrap = text::TextWrapping::truncate_at_width(size.x - 36.);
                    let g = ui.fonts(|f| f.layout_job(job));
                    ui.painter().galley(pos2(b.left() + 18. + 3. * hot, b.center().y - g.size().y * 0.5), g, blend(SOFT, WHITE, hot));
                    if row.on {
                        ui.painter().add(Shape::convex_polygon(vec![b.left_center() + vec2(0., -9.), b.left_center() + vec2(8., 0.), b.left_center() + vec2(0., 9.)], RED, Stroke::NONE));
                    }
                    focus_ring(ui, &res);
                    if res.clicked() {
                        hit = Some(n);
                    }
                }
            });
        if open {
            let away = ui.input(|i| i.pointer.any_pressed() && i.pointer.interact_pos().is_some_and(|p| !area.response.rect.contains(p) && !owner.contains(p)));
            if hit.is_some() || away || ui.input(|i| i.key_pressed(Key::Escape)) {
                self.menu = None;
            }
        }
        hit
    }

    fn home(&mut self, ui: &mut Ui, full: Rect, o: Vec2, shown: f32) {
        let usable = shown > 0.6;
        let slide = Rect::from_center_size(pos2(slide::SLIDE[0], slide::SLIDE[1]) + o, slide::GLASS.into());
        let ready = self.idle() && usable;
        let play = ui.interact(slide, Id::new("play"), if ready { Sense::click() } else { Sense::hover() });
        play.widget_info(|| WidgetInfo::labeled(WidgetType::Button, ready, "Launch"));
        self.over = ready && (play.hovered() || play.has_focus());
        self.down = play.is_pointer_button_down_on();
        if play.has_focus() && !play.hovered() {
            focus_ring(ui, &play);
        }
        let play = play.on_hover_cursor(if ready { CursorIcon::PointingHand } else { CursorIcon::Default });
        if ready && play.clicked() {
            self.clicked_at = play.interact_pointer_pos().map(|p| (p - o).into());
            self.play(None);
        }
        let mid = slide.center().x;
        ui.scope(|ui| {
            ui.set_opacity(shown);
            // Which game starts: always in sight, one click.
            let y = slide.bottom() + 33.;
            let can = usable && self.idle();
            let row = Rect::from_center_size(pos2(mid, y), vec2(slide.width(), 34.));
            let mods = self.modes.enabled(self.choice);
            // Greyed while a game is open.
            ui.scope(|ui| {
                ui.multiply_opacity(ease(ui, Id::new("can-pick"), self.idle(), 0.2) * 0.55 + 0.45);
                if self.allow_legacy {
                    let (a, b) = (row.with_max_x(row.left() + 152.), row.with_min_x(row.left() + 162.));
                    let old = self.choice == GameVersion::Gore1710;
                    if let Some(old) = pair(ui, "pick-version", a, ["1.8.9", "1.7.10"], old, can) {
                        let v = if old { GameVersion::Gore1710 } else { GameVersion::Gore189 };
                        self.pick_version(v, self.modes.enabled(v));
                    }
                    if let Some(mods) = pair(ui, "pick-mods", b, ["Normal", "With mods"], mods, can) {
                        self.pick_version(self.choice, mods);
                    }
                } else if let Some(mods) = pair(ui, "pick-mods", row, ["1.8.9", "1.8.9 with mods"], mods, can) {
                    self.pick_version(self.choice, mods);
                }
            });
            if !self.status.is_empty() {
                let mut job = text::LayoutJob::simple(self.status.clone(), FontId::proportional(16.), SOFT, 400.);
                job.halign = Align::Center;
                job.wrap.max_rows = 1;
                let g = ui.fonts(|f| f.layout_job(job));
                let s = Rect::from_center_size(pos2(mid, y + 23. + g.size().y * 0.5), g.size());
                ui.painter().galley(pos2(mid, s.top()), g, SOFT);
                let s = ui.interact(s, Id::new("status"), Sense::click());
                if s.on_hover_text(&self.status).clicked() {
                    self.status.clear();
                }
            }
            self.servers_row(ui, full, o, usable);
        });
    }
    fn servers_row(&mut self, ui: &mut Ui, full: Rect, o: Vec2, usable: bool) {
        let (left, wide) = (140. + o.x, 900.);
        let bottom = full.bottom() - 52.;
        let top = bottom - 96.;
        let click = if usable { Sense::click() } else { Sense::hover() };
        ui.painter().text(pos2(left, top - 12.), Align2::LEFT_TOP, "Quick join", head(23.), SOFT);
        let name = ui.painter().layout_no_wrap("Add or edit servers".into(), head(21.), Color32::PLACEHOLDER);
        let ed = Rect::from_min_size(pos2(left + wide - name.size().x, top - 12.), vec2(name.size().x, 30.));
        let res = ui.interact(ed, Id::new("edit-servers"), click).on_hover_cursor(CursorIcon::PointingHand);
        res.widget_info(|| WidgetInfo::labeled(WidgetType::Button, usable, "Add or edit servers"));
        let hot = ease(ui, res.id.with("hot"), res.hovered(), 0.14);
        ui.painter().galley(ed.left_center() - vec2(0., name.size().y * 0.5), name, blend(SOFT, WHITE, hot));
        focus_ring(ui, &res);
        if res.clicked() {
            let mut list = self.servers.clone();
            if list.len() < quick_join::MOST {
                list.push(Default::default());
            }
            self.editing = Some(list);
        }
        if self.servers.is_empty() {
            ui.painter().text(pos2(left, top + 52.), Align2::LEFT_CENTER, "No servers yet. Add your own to join with one click.", FontId::proportional(17.), SOFT);
        }
        let pages = self.servers.len().div_ceil(3).max(1);
        self.server_page = self.server_page.min(pages - 1);
        if pages > 1 {
            let x = ed.left() - 84.;
            for (n, right) in [(0., false), (1., true)] {
                let r = Rect::from_min_size(pos2(x + n * 32., top - 12.), vec2(32., 30.));
                let can = usable && if right { self.server_page + 1 < pages } else { self.server_page > 0 };
                let res = ui.interact(r, Id::new(("servers-page", right)), if can { Sense::click() } else { Sense::hover() })
                    .on_hover_cursor(if can { CursorIcon::PointingHand } else { CursorIcon::Default });
                res.widget_info(|| WidgetInfo::labeled(WidgetType::Button, can, if right { "More servers" } else { "Previous servers" }));
                let hot = ease(ui, res.id.with("hot"), res.hovered() && can, 0.14);
                let lit = ease(ui, res.id.with("can"), can, 0.2) * 0.7 + 0.3;
                let s = if right { 1. } else { -1. };
                let c = r.center() + vec2(0., 1.);
                let pts = vec![c + vec2(-5. * s, -7.), c + vec2(7. * s, 0.), c + vec2(-5. * s, 7.)];
                ui.painter().add(Shape::convex_polygon(pts, blend(SOFT, WHITE, hot).gamma_multiply(lit), Stroke::NONE));
                focus_ring(ui, &res);
                if res.clicked() {
                    self.server_page = if right { self.server_page + 1 } else { self.server_page - 1 };
                }
            }
        }
        // The row glides to its page and can turn around half way.
        let gap = self.server_page as f32 - self.server_at;
        if gap.abs() < 0.002 {
            self.server_at = self.server_page as f32;
        } else {
            self.server_at += gap * (1. - (-ui.input(|i| i.stable_dt).min(0.05) * 13.).exp());
            ui.ctx().request_repaint();
        }
        let cell = (wide - 56.) / 3.;
        let window = Rect::from_min_size(pos2(left, top + 22.), vec2(wide, 78.));
        for (n, s) in self.servers.clone().into_iter().enumerate() {
            let x = left + (n as f32 - self.server_at * 3.) * (cell + 28.);
            let r = Rect::from_min_size(pos2(x, top + 30.), vec2(cell, 66.));
            let seen = r.intersect(window);
            if seen.width() < 1. {
                continue;
            }
            let can = usable && self.idle() && n / 3 == self.server_page;
            let res = ui.interact(seen, Id::new(("join", n)), if can { Sense::click() } else { Sense::hover() });
            res.widget_info(|| WidgetInfo::labeled(WidgetType::Button, can, format!("Join {}", s.name)));
            let hot = ease(ui, res.id.with("hot"), res.hovered() && can, 0.24);
            // Only while gliding do names meet the edge of the row.
            let edge = if gap.abs() < 0.002 { r.expand(8.) } else { window };
            let mut p = ui.painter().with_clip_rect(r.expand(8.).intersect(edge));
            // Greyed while a game is open.
            p.multiply_opacity(ease(ui, res.id.with("can"), self.idle(), 0.2) * 0.6 + 0.4);
            let dy = if res.is_pointer_button_down_on() { 1. } else { 0. };
            let fit = |text: &str, font: FontId, color| {
                let mut job = text::LayoutJob::simple_singleline(text.to_owned(), font, color);
                job.wrap = text::TextWrapping::truncate_at_width(cell);
                p.layout_job(job)
            };
            p.galley(r.min + vec2(0., dy - 5.), fit(&s.name, head(30.), WHITE), WHITE);
            p.galley(r.min + vec2(0., 38. + dy), fit(&s.address, FontId::proportional(15.), SOFT), SOFT);
            let line = Rect::from_min_max(pos2(r.left(), r.bottom() - 5.), r.max);
            blade(&p, line, Color32::from_rgb(92, 21, 24), 1.);
            blade(&p, line, RED, hot);
            focus_ring(ui, &res);
            if can && res.on_hover_cursor(CursorIcon::PointingHand).clicked() {
                self.clicked_at = None;
                self.play(Some(s));
            }
        }
    }
    fn edit_servers(&mut self, ctx: &Context) {
        let Some(mut list) = self.editing.take() else { return };
        let (mut keep, mut save) = (true, false);
        // A name without an address is a mistake too. Only an empty row is left out.
        let wrong = list.iter().enumerate().find_map(|(n, s)| {
            let (name, address) = (s.name.trim(), s.address.trim());
            match address.is_empty() {
                true if name.is_empty() => None,
                true => Some((n, format!("Enter the address of {name}."))),
                false => quick_join::split(address).err().map(|e| (n, e.to_string())),
            }
        });
        let dialog = Modal::new(Id::new("servers"))
            .backdrop_color(Color32::from_black_alpha(170))
            .frame(Frame::new().inner_margin(24).fill(Color32::from_rgb(13, 5, 6)))
            .show(ctx, |ui| {
                ui.set_width(560.);
                ui.label(RichText::new("Your servers").font(head(32.)));
                ui.label(RichText::new(format!("You can have up to {}. The top three show first.", quick_join::MOST)).color(SOFT));
                ui.add_space(8.);
                let mut gone = None;
                for (n, s) in list.iter_mut().enumerate() {
                    let bad = wrong.as_ref().is_some_and(|w| w.0 == n && !s.address.trim().is_empty());
                    ui.horizontal(|ui| {
                        ui.add(TextEdit::singleline(&mut s.name).id(Id::new(("server-name", n))).hint_text(RichText::new("Name").color(FAINT)).char_limit(24).desired_width(170.).margin(vec2(10., 7.)));
                        ui.add(TextEdit::singleline(&mut s.address).id_salt(("address", n)).hint_text(RichText::new("play.example.com").color(FAINT)).char_limit(260)
                            .text_color_opt(bad.then_some(Color32::from_rgb(255, 120, 110))).desired_width(ui.available_width() - 62.).margin(vec2(10., 7.)));
                        let (r, res) = ui.allocate_exact_size(vec2(32., 32.), Sense::click());
                        let res = res.on_hover_cursor(CursorIcon::PointingHand).on_hover_text("Remove");
                        res.widget_info(|| WidgetInfo::labeled(WidgetType::Button, true, format!("Remove {}", s.name)));
                        let line = Stroke::new(1.6, blend(SOFT, RED, ease(ui, res.id.with("hot"), res.hovered(), 0.14)));
                        let c = r.center();
                        ui.painter().line_segment([c - vec2(5., 5.), c + vec2(5., 5.)], line);
                        ui.painter().line_segment([c + vec2(-5., 5.), c + vec2(5., -5.)], line);
                        focus_ring(ui, &res);
                        if res.clicked() {
                            gone = Some(n);
                        }
                    });
                }
                if let Some(n) = gone {
                    list.remove(n);
                }
                ui.add_space(4.);
                // Still typing is not an error, so only a bad address turns red.
                let bad = wrong.as_ref().is_some_and(|w| list.get(w.0).is_some_and(|s| !s.address.trim().is_empty()));
                ui.add(Label::new(RichText::new(wrong.as_ref().map_or(" ", |w| &w.1)).color(if bad { Color32::from_rgb(255, 120, 110) } else { SOFT })));
                ui.horizontal(|ui| {
                    ui.add_enabled_ui(wrong.is_none(), |ui| save = button(ui, "Save servers", true).clicked());
                    keep = !button(ui, "Cancel", false).clicked();
                    if list.len() < quick_join::MOST {
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            if button(ui, "Add another", false).clicked() {
                                ui.memory_mut(|m| m.request_focus(Id::new(("server-name", list.len()))));
                                list.push(Default::default());
                            }
                        });
                    }
                });
                let r = ui.min_rect().expand(24.);
                ui.painter().with_clip_rect(r).rect_filled(Rect::from_min_max(pos2(r.left(), r.bottom() - 3.), r.max), 0, RED);
            });
        if save {
            list.retain(|s| !s.address.trim().is_empty());
            for s in &mut list {
                s.address = s.address.trim().to_owned();
                s.name = s.name.trim().to_owned();
                if s.name.is_empty() {
                    s.name = s.address.clone();
                }
            }
            match quick_join::save(&self.data, &list) {
                Ok(()) => {
                    // Show a server that was just added.
                    if list.len() > self.servers.len() {
                        self.server_page = (list.len() - 1) / 3;
                    }
                    self.servers = list;
                }
                Err(_) => self.status = "Could not save the servers.".into(),
            }
        } else if keep && !dialog.should_close() {
            self.editing = Some(list);
        }
    }

    /// Mods, Settings and Accounts: text over the darkened scene.
    fn sheet(&mut self, ui: &mut Ui, full: Rect, k: f32, owner: windows_sys::Win32::Foundation::HWND) {
        let title = match self.page {
            Page::Mods => "Mods",
            Page::Shots => "Screenshots",
            Page::Settings => "Settings",
            _ => "Accounts",
        };
        let left = full.left() + 132.;
        let foot = if self.status.is_empty() { 40. } else { 78. };
        let r = Rect::from_min_max(pos2(left, full.top() + 84.), pos2(full.right() - 40., full.bottom() - foot)).translate(vec2(0., 8. * (1. - k)));
        ui.scope(|ui| {
            ui.set_opacity(k);
            ui.painter().text(pos2(left, full.top() + 36.), Align2::LEFT_CENTER, title, head(42.), WHITE);
            ui.scope_builder(UiBuilder::new().max_rect(r).layout(Layout::top_down(Align::Min)), |ui| {
                ui.set_clip_rect(r.expand2(vec2(8., 4.)));
                match self.page {
                    Page::Mods => self.mods(ui, owner),
                    Page::Shots => self.shots.page(ui, &mut self.status),
                    Page::Settings => self.settings(ui),
                    _ => { ui.add_enabled_ui(self.idle(), |ui| self.accounts_page(ui)); }
                }
            });
            if !self.status.is_empty() {
                let s = Rect::from_min_max(pos2(left, full.bottom() - 70.), pos2(full.right() - 40., full.bottom() - 38.));
                ui.scope_builder(UiBuilder::new().max_rect(s).layout(Layout::left_to_right(Align::Center)), |ui| {
                    if self.job.is_some() {
                        ui.add(Spinner::new().color(RED).size(17.));
                    }
                    let res = ui.add(Label::new(RichText::new(&self.status).size(16.).color(WHITE)).truncate().sense(Sense::click()));
                    if res.on_hover_text(&self.status).clicked() && self.job.is_none() {
                        self.status.clear();
                    }
                });
            }
        });
    }
}

/// Repaint after `s` seconds. egui takes one predicted frame off every delay, so it is added here.
fn later(ctx: &Context, s: f32) {
    let guess = ctx.input(|i| i.predicted_dt);
    ctx.request_repaint_after(Duration::from_secs_f32((s + guess).max(0.0005)));
}

impl eframe::App for Launcher {
    #[cfg(feature = "gore-ui-demo")]
    fn raw_input_hook(&mut self, _ctx: &Context, raw: &mut RawInput) {
        self.demo_input(raw);
    }
    fn update(&mut self, ctx: &Context, frame: &mut eframe::Frame) {
        self.screen.wait();
        #[cfg(feature = "gore-ui-demo")]
        let began = std::time::Instant::now();
        launcher_display_shortcuts(ctx);
        // The picture keeps its shape and grows with the window.
        let size = ctx.screen_rect().size() * ctx.zoom_factor();
        let zoom = zoom_for(size.x, size.y);
        if (ctx.zoom_factor() - zoom).abs() > 0.001 {
            ctx.set_zoom_factor(zoom);
        }
        self.tick(ctx);
        #[cfg(feature = "gore-ui-demo")]
        self.demo(ctx);
        let owner: windows_sys::Win32::Foundation::HWND = match frame.window_handle().map(|h| h.as_raw()) {
            Ok(RawWindowHandle::Win32(w)) => w.hwnd.get() as _,
            _ => std::ptr::null_mut(),
        };
        self.screen.follow(owner);
        #[cfg(all(feature = "gore-bootstrap-owner-release", feature = "gore-future-1710"))]
        if self.supervised {
            let idle = self.idle();
            if let Some(problem) = self.recheck.tick(ctx, &self.data, idle) {
                self.status = problem.into();
            }
        }
        if self.account.is_some() && ctx.input(|i| i.viewport().close_requested()) {
            ctx.send_viewport_cmd(ViewportCommand::CancelClose);
            self.status = "Finish or cancel sign-in first.".into();
        }
        let full = ctx.screen_rect();
        let o = vec2(full.width() - slide::W, full.height() - slide::H) * 0.5;
        let home = self.page == Page::Home;
        let (focused, minimized, hover, down) = ctx.input(|i| (
            i.viewport().focused != Some(false), i.viewport().minimized == Some(true), i.pointer.hover_pos(), i.pointer.primary_down(),
        ));
        let cover = ctx.animate_bool_with_time_and_easing(Id::new("cover"), !home, 0.22, emath::easing::cubic_out);
        let busy = self.launch.is_some() || self.pretend.is_some();
        let running = self.launch.as_ref().is_some_and(|l| l.running) || self.pretend == Some(true);
        let mood = slide::Mood {
            mouse: hover.map(|p| (p - o).into()), over: self.over && home && self.menu.is_none(), down: self.down && down,
            cover, old_game: self.choice == GameVersion::Gore1710, busy, running,
        };

        // ---- time ----
        let now = std::time::Instant::now();
        let since = now.duration_since(self.drawn).as_secs_f32();
        let way = pace(&Moment {
            minimized, focused, game: running, home: home && cover == 0., calm: self.calm, refresh: self.screen.refresh,
            lively: self.scene.lively() || (cover > 0. && cover < 1.) || self.over,
        });
        let fresh = match way {
            Pace::Every => true,
            Pace::After(s) => since > s - 0.0015,
            // Moving to another page still has to show.
            Pace::Still => !minimized && (self.last_cover != cover),
        };
        if fresh {
            self.drawn = now;
            self.last_cover = cover;
            let dt = since.min(0.05);
            self.time += dt;
            self.scene.step(dt, &mood);
        }
        match way {
            Pace::Every => ctx.request_repaint(),
            Pace::After(s) => later(ctx, if fresh { s } else { (s - since).max(0.001) }),
            Pace::Still => {}
        }

        // ---- interface ----
        CentralPanel::default().frame(Frame::new().fill(BACK)).show(ctx, |ui| {
            if self.scene.works() {
                self.scene.show(ui, &mood, fresh);
            } else {
                self.plain(ui, full, o, cover);
            }
            let away = (0. ..0.95).contains(&self.scene.progress());
            let shown = 1. - ui.ctx().animate_bool_with_time(Id::new("away"), away, 0.42);
            let floor = ui.interact(full, Id::new("floor"), Sense::click());
            if home && floor.is_pointer_button_down_on() && ui.input(|i| i.pointer.primary_pressed()) && self.menu.is_none() {
                if let Some(p) = floor.interact_pointer_pos() {
                    self.scene.splash((p - o).into());
                }
            }
            self.chrome(ui, full, shown);
            self.over = false;
            self.down = false;
            if home {
                self.home(ui, full, o, shown * (1. - cover));
            } else {
                self.sheet(ui, full, cover * shown, owner);
            }
            let p = self.scene.progress();
            if (0. ..0.95).contains(&p) {
                let k = ((p - 0.12) / 0.09).clamp(0., 1.) * (1. - (p - 0.87) / 0.07).clamp(0., 1.);
                ui.painter().text(pos2(slide::SLIDE[0], slide::SLIDE[1] + 79.) + o, Align2::CENTER_CENTER, &self.say, head(27.), tint(WHITE, k));
            }
        });
        self.edit_servers(ctx);
        self.ask_privacy(ctx);
        if self.editing.is_none() && !self.ask {
            launcher_edge_drag(ctx);
        }
        self.console.show(ctx);
        #[cfg(feature = "gore-ui-demo")]
        self.script.worked(began.elapsed().as_secs_f32());
    }
    fn on_exit(&mut self, gl: Option<&eframe::glow::Context>) {
        if let Some(gl) = gl {
            self.scene.free(gl);
        }
    }
}

impl Launcher {
    /// Without a working graphics driver: no scene, same controls.
    fn plain(&self, ui: &Ui, full: Rect, o: Vec2, cover: f32) {
        let p = ui.painter();
        p.rect_filled(Rect::from_min_max(full.min, pos2(full.left() + 92., full.bottom())), 0, Color32::from_rgb(12, 4, 6));
        p.text(full.min + vec2(46., 56.), Align2::CENTER_CENTER, "G", head(56.), RED);
        if cover < 1. {
            p.text(pos2(354., 230.) + o, Align2::CENTER_CENTER, "Gore Client", head(84.), WHITE);
            let r = Rect::from_center_size(pos2(slide::SLIDE[0], slide::SLIDE[1]) + o, slide::GLASS.into());
            p.rect_filled(r, 0, if self.over { RED } else { DEEP });
            let word = if self.launch.is_some() { "Running" } else { "Launch" };
            p.text(r.center(), Align2::CENTER_CENTER, word, head(52.), WHITE);
        }
    }
}
