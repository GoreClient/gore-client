//! Native Rust launcher. The game, account dialog and updater retain separate processes.
use anyhow::{Context as _, Result};
use eframe::egui::{Context, *};
use raw_window_handle::{HasWindowHandle, RawWindowHandle};
use std::{
    fs::{self, File},
    io::{BufRead, BufReader, Read},
    os::windows::process::CommandExt,
    path::{Path, PathBuf},
    process::{Child, Command, Stdio},
    sync::mpsc,
    time::Duration,
};
#[path = "account_return.rs"]
mod account_return;
#[path = "catalog.rs"]
mod catalog;
#[path = "native_console.rs"]
mod native_console;
#[path = "shots.rs"]
mod shots;
#[path = "skin_face.rs"]
mod skin_face;
#[path = "slide/mod.rs"]
mod slide;
use crate::quick_join;
#[cfg(all(feature = "gore-bootstrap-owner-release", feature = "gore-future-1710"))]
#[path = "update_card.rs"]
mod update_card;
use native_console::{GameConsole, detached::WindowState as ConsoleWindow};
include!("native_actions.rs");
include!("native_slide_ui.rs");
fn update(text: &mut String, _state: &str, msg: &str) {
    *text = msg.to_owned();
}
fn gore_app_icon() -> std::sync::Arc<IconData> {
    static ICON: std::sync::OnceLock<std::sync::Arc<IconData>> = std::sync::OnceLock::new();
    ICON.get_or_init(|| {
        let pixels: &[u8; 64 * 64 * 4] = include_bytes!("../windows/gore-g.rgba");
        std::sync::Arc::new(IconData { rgba: pixels.to_vec(), width: 64, height: 64 })
    }).clone()
}

const RED: Color32 = Color32::from_rgb(211, 22, 29);
const SOFT: Color32 = Color32::from_rgb(191, 169, 155);
const FAINT: Color32 = Color32::from_rgb(112, 96, 90);
const WHITE: Color32 = Color32::from_rgb(243, 228, 207);
const BACK: Color32 = Color32::from_rgb(7, 3, 4);
const PANEL: Color32 = Color32::from_rgb(34, 18, 18);
fn bold(size: f32) -> FontId {
    FontId::new(size, FontFamily::Name("bold".into()))
}
fn label(ui: &Ui, pt: Pos2, text: &str, size: f32, color: Color32) {
    ui.painter().text(
        pt,
        Align2::CENTER_CENTER,
        text,
        if size >= 22. {
            bold(size)
        } else {
            FontId::proportional(size)
        },
        color,
    );
}
#[derive(PartialEq, Clone, Copy)]
enum Page {
    Home,
    Mods,
    Shots,
    Settings,
    Accounts,
}
enum Done {
    Search(Vec<catalog::Hit>),
    Review(catalog::Plan),
    Installed(String),
    Status(String),
}
struct Launcher {
    exe: PathBuf,
    data: PathBuf,
    jar: PathBuf,
    choice: GameVersion,
    modes: LaunchModes,
    allow_legacy: bool,
    supervised: bool,
    #[cfg(all(feature = "gore-bootstrap-owner-release", feature = "gore-future-1710"))]
    recheck: update_card::Card,
    /// The page of the settings: 0 game, 1 startup, 2 privacy.
    tab: u8,
    privacy: crate::privacy::Choice,
    /// The privacy question is still open.
    ask: bool,
    prefs: Selection,
    scene: slide::Scene,
    icons_tex: TextureHandle,
    plain_face: TextureHandle,
    servers: Vec<quick_join::Server>,
    editing: Option<Vec<quick_join::Server>>,
    // Three servers show at a time: the chosen page, and where the row is on its way there.
    server_page: usize,
    server_at: f32,
    menu: Option<Menu>,
    /// Where the mouse was pressed last, in the picture.
    clicked_at: Option<[f32; 2]>,
    /// What the screen says while the show runs.
    say: String,
    over: bool,
    down: bool,
    /// Windows' own switch for animations is off.
    calm: bool,
    time: f32,
    drawn: std::time::Instant,
    screen: slide::Screen,
    last_cover: f32,
    /// What to do with the window once the show is over.
    after_show: Option<Behavior>,
    console_due: bool,
    names: Option<mpsc::Receiver<Option<(Vec<(String, String)>, Option<String>)>>>,
    /// The settings as they are on disk.
    saved: String,
    /// Test builds act as if a game were starting (false) or running (true).
    pretend: Option<bool>,
    #[cfg(feature = "gore-ui-demo")]
    script: native_demo::Script,
    face: skin_face::Slot,
    shots: shots::Shots,
    page: Page,
    status: String,
    job: Option<mpsc::Receiver<Result<Done>>>,
    launch: Option<Launch>,
    console: ConsoleWindow,
    account: Option<Child>,
    players: Vec<(String, String)>,
    selected: Option<String>,
    forget: Option<String>,
    icon_tx: mpsc::Sender<(String, ColorImage)>,
    icons: std::collections::HashMap<String, TextureHandle>,
    pending_icons: Option<mpsc::Receiver<(String, ColorImage)>>,
    requested: std::collections::HashSet<String>,
    hits: Vec<catalog::Hit>,
    forge_search: bool,
    mod_plan: Option<catalog::Plan>,
    query: String,
    category: usize,
    sort: usize,
    library: bool,
    installed: Vec<String>,
    loaded: bool,
}
impl Launcher {
    fn new(
        ctx: &Context,
        gl: Option<&std::sync::Arc<eframe::glow::Context>>,
        art: Result<slide::Art>,
        exe: PathBuf,
        data: PathBuf,
        jar: PathBuf,
        supervised: bool,
        allow_legacy: bool,
    ) -> Result<Self> {
        let mut fonts = FontDefinitions::default();
        let mut font = |name: &str, bytes: &'static [u8]| { fonts.font_data.insert(name.into(), FontData::from_static(bytes).into()); };
        font("ale", include_bytes!("slide/AlegreyaSans-Medium.ttf"));
        font("ale-bold", include_bytes!("slide/AlegreyaSans-Bold.ttf"));
        font("pirata", include_bytes!("slide/PirataOne-Regular.ttf"));
        // Names and mod titles in other scripts fall back to the Windows font.
        let windows = PathBuf::from(std::env::var_os("SystemRoot").unwrap_or_else(|| "C:/Windows".into()));
        let mut rest = fonts.families[&FontFamily::Proportional].clone();
        if let Ok(bytes) = fs::read(windows.join("Fonts/segoeui.ttf")) {
            fonts.font_data.insert("system".into(), FontData::from_owned(bytes).into());
            rest.insert(0, "system".into());
        }
        for (family, first) in [
            (FontFamily::Proportional, "ale"),
            (FontFamily::Name("bold".into()), "ale-bold"),
            (FontFamily::Name("head".into()), "pirata"),
        ] {
            let mut list = vec![first.to_owned()];
            list.extend(rest.iter().cloned());
            fonts.families.insert(family, list);
        }
        ctx.set_fonts(fonts);
        let mut style = (*ctx.style()).clone();
        style.visuals = Visuals::dark();
        let v = &mut style.visuals;
        v.override_text_color = Some(WHITE);
        v.selection.bg_fill = Color32::from_rgb(120, 14, 18);
        v.selection.stroke = Stroke::new(1., WHITE);
        v.hyperlink_color = Color32::from_rgb(255, 120, 110);
        v.window_fill = Color32::from_rgb(13, 5, 6);
        v.window_stroke = Stroke::NONE;
        v.panel_fill = BACK;
        v.extreme_bg_color = Color32::from_rgb(20, 9, 10);
        v.handle_shape = style::HandleShape::Rect { aspect_ratio: 0.45 };
        v.slider_trailing_fill = true;
        // Nothing here has round corners or soft shadows.
        v.window_shadow = Shadow::NONE;
        v.popup_shadow = Shadow::NONE;
        v.window_corner_radius = CornerRadius::ZERO;
        v.menu_corner_radius = CornerRadius::ZERO;
        let w = &mut v.widgets;
        for (state, fill, line) in [
            (&mut w.noninteractive, PANEL, Stroke::new(1., Color32::from_rgb(58, 22, 24))),
            (&mut w.inactive, PANEL, Stroke::NONE),
            (&mut w.hovered, Color32::from_rgb(60, 24, 25), Stroke::new(1., SOFT)),
            (&mut w.active, DEEP, Stroke::new(1., WHITE)),
            (&mut w.open, Color32::from_rgb(60, 24, 25), Stroke::NONE),
        ] {
            state.corner_radius = CornerRadius::ZERO;
            state.bg_fill = fill;
            state.weak_bg_fill = fill;
            state.bg_stroke = line;
            state.expansion = 0.;
        }
        style.spacing.button_padding = vec2(12., 6.);
        style.spacing.item_spacing = vec2(10., 9.);
        style.spacing.interact_size.y = 32.;
        style.spacing.scroll = style::ScrollStyle { floating: false, bar_width: 7., bar_inner_margin: 10., bar_outer_margin: 0., foreground_color: false, ..style::ScrollStyle::solid() };
        style.interaction.selectable_labels = false;
        style.text_styles.insert(TextStyle::Body, FontId::proportional(17.));
        style.text_styles.insert(TextStyle::Button, bold(16.));
        style.text_styles.insert(TextStyle::Heading, head(26.));
        style.text_styles.insert(TextStyle::Small, FontId::proportional(14.));
        ctx.set_style(style);
        let (icon_tx, rx) = mpsc::channel();
        let modes = LaunchModes::load(&data);
        let icons = image::load_from_memory_with_format(include_bytes!("slide/icons.png"), image::ImageFormat::Png)?.into_rgba8();
        let icons = ColorImage::from_rgba_unmultiplied([icons.width() as usize, icons.height() as usize], &icons);
        // Reading the saved names can wait for a disk; the window does not.
        let (names_tx, names) = mpsc::channel();
        let (names_data, names_ctx) = (data.clone(), ctx.clone());
        std::thread::spawn(move || {
            let list = crate::auth::list_accounts(&names_data).ok()
                .map(|l| (l.accounts.into_iter().map(|a| (a.id, a.name)).collect(), l.selected));
            let _ = names_tx.send(list);
            names_ctx.request_repaint();
        });
        let app = Self {
            scene: slide::Scene::new(gl, art),
            icons_tex: ctx.load_texture("icons", icons, TextureOptions { mipmap_mode: Some(TextureFilter::Linear), ..TextureOptions::LINEAR }),
            plain_face: plain_face(ctx),
            servers: quick_join::load(&data),
            editing: None,
            server_page: 0,
            server_at: 0.,
            menu: None,
            say: String::new(),
            clicked_at: None,
            over: false,
            down: false,
            calm: animations_off(),
            time: 0.,
            drawn: std::time::Instant::now(),
            screen: slide::Screen::new(),
            last_cover: 0.,
            after_show: None,
            console_due: false,
            names: Some(names),
            saved: String::new(),
            pretend: None,
            #[cfg(feature = "gore-ui-demo")]
            script: native_demo::Script::from_env(),
            #[cfg(all(feature = "gore-bootstrap-owner-release", feature = "gore-future-1710"))]
            recheck: update_card::Card::default(),
            tab: 0,
            privacy: crate::privacy::load(&data),
            ask: !crate::privacy::asked(&data),
            prefs: Selection::load(&data).checked(),
            face: skin_face::Slot::initial(&data),
            shots: shots::Shots::new(ctx),
            console: ConsoleWindow::new(&data),
            exe,
            data,
            jar,
            supervised,
            allow_legacy,
            modes,
            choice: if allow_legacy { modes.version } else { GameVersion::Gore189 },
            page: Page::Home,
            status: String::new(),
            job: None,
            launch: None,
            account: None,
            players: vec![],
            selected: None,
            forget: None,
            icon_tx,
            icons: Default::default(),
            pending_icons: Some(rx),
            requested: Default::default(),
            hits: vec![],
            forge_search: false,
            mod_plan: None,
            query: String::new(),
            category: 0,
            sort: 0,
            library: false,
            installed: vec![],
            loaded: false,
        };
        let mut app = app;
        app.saved = app.snapshot();
        Ok(app)
    }
    /// The version that can be installed right now.
    fn newer(&self) -> Option<String> {
        #[cfg(all(feature = "gore-bootstrap-owner-release", feature = "gore-future-1710"))]
        return self.recheck.newer.clone();
        #[cfg(not(all(feature = "gore-bootstrap-owner-release", feature = "gore-future-1710")))]
        None
    }
    /// Close, let GoreClient.exe install the update, and come back.
    fn update_now(&mut self, _ctx: &Context) {
        if !self.idle() {
            self.status = if self.launch.is_some() || self.pretend.is_some() { "Close the game to update." } else { "Finish what is running first, then update." }.into();
            return;
        }
        #[cfg(all(feature = "gore-bootstrap-owner-release", feature = "gore-future-1710"))]
        self.recheck.restart(_ctx);
    }
    fn restarting(&self) -> bool {
        #[cfg(all(feature = "gore-bootstrap-owner-release", feature = "gore-future-1710"))]
        return self.recheck.restarting();
        #[cfg(not(all(feature = "gore-bootstrap-owner-release", feature = "gore-future-1710")))]
        false
    }
    fn idle(&self) -> bool {
        self.launch.is_none() && self.account.is_none() && self.job.is_none() && self.pretend.is_none() && !self.scene.launching() && !self.restarting()
    }
    fn version(&self) -> &'static str {
        self.choice.mods().version()
    }
    fn accounts(&mut self) {
        match crate::auth::list_accounts(&self.data) {
            Ok(list) => {
                self.players = list.accounts.into_iter().map(|a| (a.id, a.name)).collect();
                self.selected = list.selected;
                self.face.select(&self.data, self.selected.clone(), list.selected_skin_sha256);
            }
            Err(_) => {
                self.players.clear();
                self.face = Default::default();
                self.selected = None;
                self.status = "Could not load accounts.".into();
            }
        }
    }
    fn play(&mut self, server: Option<quick_join::Server>) {
        if !self.idle() || self.ask {
            return;
        }
        #[cfg(feature = "gore-ui-demo")]
        if self.script.on {
            return self.demo_play(server.as_ref());
        }
        let mods = self.modes.enabled(self.choice);
        if mods {
            self.refresh();
            if self.installed.is_empty() {
                self.page=Page::Mods;
                self.library=false;
                self.status="Install a mod first, or pick a version without mods on Home.".into();
                return;
            }
        }
        self.accounts();
        let Some(account) = self.selected.as_ref() else {
            self.page = Page::Accounts;
            self.status = "Select an account to play.".into();
            return;
        };
        // Celeritas is the only 1.7.10 engine offered, with and without the player's mods.
        #[cfg(feature = "gore-1710-celeritas-preview")]
        let legacy_preview = self.allow_legacy && self.choice == GameVersion::Gore1710;
        #[cfg(not(feature = "gore-1710-celeritas-preview"))]
        let legacy_preview = false;
        #[allow(unused_mut)]
        let mut exe = self.exe.clone();
        let mut join = server.as_ref().map(|s| s.address.clone());
        // 1.7.10 only starts from the signed, installed release. A test build hands it over.
        #[cfg(feature = "gore-slide-preview")]
        if self.choice == GameVersion::Gore1710 {
            let Some(installed) = installed_release(&self.data) else {
                self.status = "1.7.10 needs the normal launcher to be installed.".into();
                return;
            };
            if join.take().is_some() {
                self.status = "In this test build quick join works with 1.8.9 only.".into();
                return;
            }
            exe = installed;
        }
        match Launch::start(
            &exe,
            &self.data,
            &self.jar,
            self.prefs.clone().checked(),
            account,
            mods,
            self.choice,
            legacy_preview,
            join.take().as_deref(),
        ) {
            Ok(worker) => {
                self.launch = Some(worker);
                self.status = "Starting Minecraft...".into();
                self.say = match &server {
                    Some(s) => format!("Joining {}", s.name),
                    None => format!("Minecraft {}{}", self.version(), if self.modes.enabled(self.choice) { " with mods" } else { "" }),
                };
                self.menu = None;
                self.page = Page::Home;
                // The log is read from now on; its window opens after the show.
                self.console.new_session(false);
                self.console_due = true;
                self.scene.launch(self.clicked_at);
            }
            Err(_) => {
                self.status = "Could not start Minecraft. Check the installation folder.".into()
            }
        }
    }
    fn job(
        &mut self,
        ctx: &Context,
        msg: &str,
        work: impl FnOnce() -> Result<Done> + Send + 'static,
    ) {
        if !self.idle() {
            return;
        }
        let (tx, rx) = mpsc::channel();
        self.job = Some(rx);
        self.status = msg.into();
        let ctx = ctx.clone();
        std::thread::spawn(move || {
            let _ = tx.send(work());
            ctx.request_repaint();
        });
    }
    fn tick(&mut self, ctx: &Context) {
        self.face.tick(ctx);
        if let Some(said) = self.shots.tick(ctx) {
            self.status = said;
        }
        if let Some(rx) = &self.names {
            match rx.try_recv() {
                Ok(list) => {
                    if let (Some((players, selected)), true) = (list, self.players.is_empty()) {
                        (self.players, self.selected) = (players, selected);
                    }
                    self.names = None;
                }
                Err(mpsc::TryRecvError::Disconnected) => self.names = None,
                Err(mpsc::TryRecvError::Empty) => {}
            }
        }
        if let Some(rx) = &self.pending_icons {
            while let Ok((key, pixels)) = rx.try_recv() {
                if self.icons.len() >= 96 {
                    self.icons.clear();
                    self.requested.clear();
                }
                self.icons.insert(
                    key.clone(),
                    ctx.load_texture(key, pixels, TextureOptions::LINEAR),
                );
            }
        }
        if let Some(rx) = &self.job {
            match rx.try_recv() {
                Ok(result) => {
                    self.job = None;
                    match result {
                        Ok(Done::Search(h)) => {
                            self.status = if h.is_empty() {
                                "No matching projects. Try another search.".into()
                            } else {
                                String::new()
                            };
                            self.hits = h;
                            self.loaded = true;
                        }
                        Ok(Done::Review(plan)) => {
                        self.status.clear();
                        if plan.line == self.choice.mods() && plan.forge == self.forge_search {
                            self.library = false;
                            self.mod_plan = Some(plan);
                        }
                    }
                    Ok(Done::Installed(id)) => {
                            self.refresh();
                            self.status = if id=="packs" {
                            "Packs installed. Pick 1.8.9 with mods on Home, then press Right Shift in game and select Packs.".into()
                        } else if let Some(name)=id.strip_prefix("legacyforge-") {
                            format!("Added {name} for Forge 1.8.9. Pick 1.8.9 with mods on Home to try it.")
                        } else { format!("Installed {id} for {}.", self.version()) };
                        }
                        Ok(Done::Status(s)) => self.status = s,
                        // Show the cause chain: e.g. an import rejected by an already
                        // imported JAR otherwise reads only "check already imported JARs ...".
                        Err(err) => self.status = format!("{err:#}"),
                    }
                }
                Err(mpsc::TryRecvError::Disconnected) => {
                    self.job = None;
                    self.status = "The operation stopped. Try again.".into();
                }
                _ => {}
            }
        }
        if let Some(launch) = &mut self.launch {
            let was = launch.running;
            let active = launch.update(&mut self.status, &mut self.console.state().log);
            if !active {
                let reopen_accounts = launch.reopen_accounts;
                self.launch = None;
                self.after_show = None;
                self.scene.cancel();
                self.console.state().log.mark_finished();
                // A normal Play refresh or a newly cached skin can make an icon available.
                self.face = skin_face::Slot::initial(&self.data);
                if reopen_accounts {
                    // The Play worker has exited; native Accounts is authoritative.
                    // Clear transient overlays and any previously armed Remove button.
                    self.menu = None;
                    self.forget = None;
                    self.page = Page::Accounts;
                    self.status = "Choose an account, then press Launch.".into();
                    self.accounts();
                    ctx.send_viewport_cmd(ViewportCommand::Minimized(false));
                    ctx.send_viewport_cmd(ViewportCommand::Focus);
                }
            } else if launch.running && !was {
                self.after_show = Some(launch.behavior);
            }
        }
        // The window does what the settings say, but never in the middle of the show.
        if !self.scene.launching() && self.launch.as_ref().is_some_and(|l| l.running) {
            match self.after_show.take() {
                Some(Behavior::Minimize) => ctx.send_viewport_cmd(ViewportCommand::Minimized(true)),
                Some(Behavior::Close) => ctx.send_viewport_cmd(ViewportCommand::Close),
                _ => {}
            }
        }
        if !self.scene.launching() && self.launch.is_some() && std::mem::take(&mut self.console_due) && self.prefs.console {
            self.console.open_quietly();
        }
        self.console.state().log.poll();
        if let Some(child) = &mut self.account {
            if !matches!(child.try_wait(), Ok(None)) {
                self.account = None;
                self.accounts();
                self.status = "Account list refreshed.".into();
            }
        }
        if self.launch.is_some()
            || self.account.is_some()
            || self.console.state().log.pending_drain()
            || self.job.is_some()
        {
            ctx.request_repaint_after(Duration::from_millis(180));
        }
    }
    fn feedback(&mut self) {
        if !feedback_configured() || webbrowser::open(FEEDBACK_URL).is_err() {
            self.status = "Could not open feedback.goreclient.com.".into();
        } else {
            self.status = "Feedback opened in your browser.".into();
        }
    }
    /// The changelog lives on the website, so it can be read before an update too.
    fn changelog(&mut self) {
        self.status = if webbrowser::open(CHANGELOG_URL).is_err() {
            "Could not open goreclient.com/changelogs."
        } else {
            "Changelog opened in your browser."
        }
        .into();
    }
    fn refresh(&mut self) {
        self.installed.clear();
        if let Ok(path) = crate::user_mods::directory_for(&self.data, self.choice.mods()) {
            if let Ok(files) = fs::read_dir(path) {
                self.installed = files
                    .flatten()
                    .filter_map(|f| f.file_name().into_string().ok())
                    .filter(|n| n.to_ascii_lowercase().ends_with(".jar"))
                    .take(65)
                    .collect();
                self.installed.sort();
            }
        }
    }
    fn search(&mut self, ctx: &Context) {
        let line = self.choice.mods();
        let forge = self.forge_search && line == crate::user_mods::GameLine::Ornithe189;
        let query = self.query.clone();
        let category = [
            "",
            "optimization",
            "utility",
            "decoration",
            "library",
            "social",
        ][self.category];
        let sort = ["downloads", "updated", "newest", "relevance"][self.sort];
        self.hits.clear();
        self.job(ctx, "Searching Modrinth...", move || {
            let hits = if forge {
                catalog::search_for(line, &query, category, sort, true)?
            } else {
                catalog::search(line, &query, category, sort)?
            };
            Ok(Done::Search(hits))
        });
    }
    fn mods(&mut self, ui: &mut Ui, owner: windows_sys::Win32::Foundation::HWND) {
        let ctx = ui.ctx().clone();
        let line = self.choice.mods();
        let busy = !self.idle();
        if let Some(plan) = self.mod_plan.as_ref() {
            let count = plan.filenames().count();
            let loader = if plan.forge { "Forge (experimental)" } else { "Ornithe" };
            ui.horizontal_wrapped(|ui| {
                ui.label(RichText::new("Required libraries").font(head(26.)));
                ui.label(RichText::new(format!("{loader}  ·  {}",plan.line.version())).color(SOFT));
            });
            ui.add_space(5.);
            ui.label("These files install together. Matching libraries already installed will be reused.");
            ui.add_space(9.);
            let mut apply = false;
            let mut cancel = false;
            ui.add_enabled_ui(!busy, |ui| {
                ui.horizontal(|ui| {
                    apply = button(ui, &format!("Install {count} files"), true).clicked();
                    cancel = button(ui, "Cancel", false).clicked();
                });
            });
            ui.add_space(8.);
            ScrollArea::vertical().id_salt("dependency-list").show(ui, |ui| {
                for (i,name) in plan.filenames().enumerate() {
                    ui.separator();
                    ui.horizontal(|ui| {
                        let kind = if i==0 { "Selected" } else { "Required" };
                        ui.add_sized([84.,24.], Label::new(RichText::new(kind).size(13.).color(SOFT)));
                        ui.add(Label::new(RichText::new(name).size(15.).color(WHITE)).truncate())
                            .on_hover_text(name);
                    });
                }
            });
            if cancel {
                self.mod_plan = None;
            } else if apply {
                let data = self.data.clone();
                if let Some(request) = self.mod_plan.take() {
                    self.job(&ctx, "Installing mod and required libraries...", move || {
                        Ok(Done::Installed(request.apply(&data)?))
                    });
                }
            }
            return;
        }
        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = 22.;
            if tab(ui, !self.library, "Discover").clicked() && !busy {
                self.library = false;
            }
            if tab(ui, self.library, &format!("Installed ({})", self.installed.len())).clicked() {
                self.library = true;
                self.refresh();
            }
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                ui.add_enabled_ui(!busy, |ui| {
                    if button(ui, "Import JAR", true).clicked() {
                        match choose_custom_jar(owner) {
                            Ok(Some(source)) => {
                                let data = self.data.clone();
                                self.job(&ctx, "Checking compatibility...", move || {
                                    Ok(Done::Installed(crate::user_mods::import_for(
                                        &data, &source, line,
                                    )?))
                                })
                            }
                            Ok(None) => {}
                            Err(_) => self.status = "Could not open the file picker.".into(),
                        }
                    }
                });
            });
        });
        let allow_forge = line == crate::user_mods::GameLine::Ornithe189;
        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = 18.;
            let mut on = self.modes.enabled(self.choice);
            ui.add_enabled_ui(!busy, |ui| {
                if switch(ui, &mut on, &format!("Play {} with mods", line.version())).changed() {
                    self.pick_version(self.choice, on);
                }
                if allow_forge && !self.library {
                    let old = self.forge_search;
                    if tab(ui, !self.forge_search, "Ornithe").clicked() {
                        self.forge_search = false;
                    }
                    if tab(ui, self.forge_search, "Forge").on_hover_text("Experimental. Forge support is automatic in Mods, but not every mod works.").clicked() {
                        self.forge_search = true;
                    }
                    if self.forge_search != old {
                        self.loaded = true;
                        self.search(&ctx);
                    }
                }
            });
        });
        if self.library {
            ui.horizontal(|ui| {
                if button(ui, "Open folder", false).clicked()
                    && open_custom_mods(&self.data, self.choice).is_err()
                {
                    self.status = "Could not open the mods folder.".into()
                }
                if button(ui, "Refresh", false).clicked() {
                    self.refresh()
                }
            });
            let builtin_packs=crate::official_packs::built_in_for(line);
            if self.installed.is_empty() && !builtin_packs {
                ui.add_space(28.);
                ui.heading("No mods installed for this version");
                ui.label("Choose Discover or import a compatible JAR.");
            }
            if crate::official_packs::BUILT_IN && !builtin_packs {
                ui.label("1.7.10 uses Minecraft's local Resource Packs. Online Packs requires 1.8.9.");
            }
            ScrollArea::vertical().show(ui, |ui| {
                if builtin_packs {
                    ui.label("Packs · Included with and without mods · Right Shift → Mods → Packs");
                }
                for name in &self.installed {
                    if builtin_packs && name=="mod-packs.jar" {continue}
                    ui.separator();
                    if name=="mod-packs.jar" {
                        ui.label("Packs   ·   Right Shift → Packs in game");
                    } else if name=="mod-forgecompat.jar" {
                        ui.label("ForgeCompat   ·   1.1.11   ·   Existing local copy");
                    } else if let Some(id)=name.strip_prefix("mod-legacyforge-") {
                        ui.label(format!("{}   ·   Forge 1.8.9 (experimental)",id.trim_end_matches(".jar")));
                    } else {ui.label(name);}
                }
            });
            return;
        }
        ui.horizontal_wrapped(|ui| {
            let edit = ui.add(
                TextEdit::singleline(&mut self.query)
                    .hint_text("Search Modrinth")
                    .char_limit(100)
                    .margin(vec2(10., 7.))
                    .desired_width((ui.available_width() - 520.).max(145.)),
            );
            let before = (self.category, self.sort);
            ComboBox::from_id_salt("cat")
                .width(116.)
                .show_index(ui, &mut self.category, 6, |i| {
                    [
                        "All categories",
                        "Optimization",
                        "Utility",
                        "Decoration",
                        "Library",
                        "Social",
                    ][i]
                });
            ComboBox::from_id_salt("sort")
                .width(110.)
                .show_index(ui, &mut self.sort, 4, |i| {
                    ["Popular", "Updated", "Newest", "Relevance"][i]
                });
            let enter = edit.lost_focus() && ui.input(|i| i.key_pressed(Key::Enter));
            if button(ui, "Search", false).clicked()
                || enter
                || before != (self.category, self.sort)
            {
                if busy {
                    (self.category, self.sort) = before;
                } else {
                    self.search(&ctx)
                }
            }
            if ui.link("CurseForge ↗").clicked() {
                let mut url =
                    reqwest::Url::parse("https://www.curseforge.com/minecraft/search").unwrap();
                url.query_pairs_mut()
                    .append_pair("class", "mc-mods")
                    .append_pair("search", &self.query)
                    .append_pair("version", line.version());
                let _ = webbrowser::open(url.as_str());
            }
        });
        if !self.loaded && !busy {
            self.loaded = true;
            self.search(&ctx)
        }
        let mut install = None;
        let mut jobs = Vec::new();
        ScrollArea::vertical()
            .id_salt(("catalog", self.forge_search, line.version()))
            .auto_shrink([false, false])
            .show(ui, |ui| {
                let featured=!self.forge_search && line==crate::user_mods::GameLine::Ornithe189
                    && self.query.trim().is_empty() && self.category==0;
                let builtin_packs=crate::official_packs::built_in_for(line);
                let packs_installed=builtin_packs||self.installed.iter().any(|n| n=="mod-packs.jar");
                if featured && mod_row(
                    ui,
                    if builtin_packs {"Included"} else if packs_installed {"Installed"} else {"Install"},
                    self.icons.get("luIt8aWe"),
                    "Packs",
                    if builtin_packs {"Browse and apply packs in either launch mode. Right Shift → Mods → Packs."}
                    else {"Browse texturepacks.gg in game with Right Shift → Mods → Packs."},
                    "Ornithe  ·  1.8.9  ·  No ForgeCompat needed",
                    "luIt8aWe",
                    busy||packs_installed,
                ) {
                    install=Some("luIt8aWe".to_owned());
                }
                let clip = ui.clip_rect();
                for hit in &self.hits {
                    if hit.project_id=="NKspqYSQ" { continue; }
                    let y = ui.next_widget_position().y;
                    if y > clip.top() - 120. && y < clip.bottom() + 120. {
                        if let Some(url) = &hit.icon_url {
                            if !self.icons.contains_key(&hit.project_id)
                                && self.requested.insert(hit.project_id.clone())
                            {
                                jobs.push((hit.project_id.clone(), url.clone()));
                            }
                        }
                    }
                    let byline = format!("{}  ·  {} downloads", hit.author, hit.downloads);
                    if (featured||builtin_packs) && hit.project_id=="luIt8aWe" { continue; }
                    let installed=packs_installed && hit.project_id=="luIt8aWe";
                    if mod_row(
                        ui,
                        if installed {"Installed"} else {"Install"},
                        self.icons.get(&hit.project_id),
                        &hit.title,
                        &hit.description,
                        &byline,
                        &hit.project_id,
                        busy||installed,
                    ) {
                        install = Some(hit.project_id.clone());
                    }
                }
            });
        if !jobs.is_empty() {
            let c = ctx.clone();
            let tx = self.icon_tx.clone();
            std::thread::spawn(move || catalog::icons(c, jobs, tx));
        }
        if let Some(id) = install {
            let data = self.data.clone();
            let forge = self.forge_search;
            self.job(&ctx, "Checking release and JAR...", move || {
                if id=="luIt8aWe" || id=="NKspqYSQ" {
                    return Ok(Done::Installed(catalog::install(&data, line, &id)?));
                }
                let plan=catalog::prepare(line,&id,forge)?;
                if plan.filenames().count()>1 {
                    return Ok(Done::Review(plan));
                }
                Ok(Done::Installed(plan.apply(&data)?))
            });
        }
    }
    fn settings(&mut self, ui: &mut Ui) {
        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing.x = 22.;
            for (page, label) in [(0, "Game"), (1, "Startup"), (2, "Privacy")] {
                if tab(ui, self.tab == page, label).clicked() {
                    self.tab = page;
                    // The game may have changed them since.
                    self.privacy = crate::privacy::load(&self.data);
                }
            }
        });
        ui.add_space(9.);
        if self.tab == 2 {
            return self.privacy_page(ui);
        }
        ScrollArea::vertical().show(ui, |ui| {
            ui.spacing_mut().item_spacing.x = 48.;
            ui.columns(2, |cols| {
                for col in cols.iter_mut() {
                    col.spacing_mut().item_spacing.x = 9.;
                    col.spacing_mut().item_spacing.y = 9.;
                }
                if self.tab == 1 {
                    let enabled = self.choice == GameVersion::Gore189 && self.launch.is_none();
                    for (i, ui) in cols.iter_mut().enumerate() {
                        ui.heading(if i == 0 { "Renderer" } else { "Performance" });
                        ui.add_enabled_ui(enabled, |ui| {
                            for (key, name, group) in [
                                ("celeritas", "Celeritas", 0),
                                ("sarcio", "Sarcio", 0),
                                ("compact-vertices", "Compact vertices", 0),
                                ("frame-queue", "Frame queue", 0),
                                ("direct-window", "Direct window", 0),
                                ("exclusive", "Exclusive fullscreen", 0),
                                ("windows-priority-boost", "Windows priority boost", 1),
                                ("async-logger", "Async logger", 1),
                                ("dynamic-fps", "Dynamic FPS", 1),
                                ("skip-alpha-fill", "Skip alpha fill", 1),
                            ] {
                                if i == group {
                                    if let Some(val) = self.prefs.startup.get_mut(key) {
                                        switch(ui, val, name);
                                    }
                                }
                            }
                        });
                    }
                    if !enabled {
                        cols[1].label(
                            RichText::new(
                                "Select 1.8.9 and close the game to edit startup options.",
                            )
                            .color(SOFT),
                        );
                    }
                    return;
                }
                let ui = &mut cols[0];
                ui.heading("Minecraft");
                ui.label(RichText::new("Memory allocation").color(SOFT));
                ui.spacing_mut().slider_width = ui.available_width() - 112.;
                ui.add(
                    Slider::new(&mut self.prefs.memory, 1024..=8192)
                        .step_by(256.)
                        .suffix(" MiB"),
                );
                ui.add_space(5.);
                ui.add_enabled_ui(self.choice == GameVersion::Gore189, |ui| {
                    let mut packs = self.prefs.separate_packs.unwrap_or(false);
                    if switch(ui, &mut packs, "Separate resource pack folder").changed()
                    {
                        self.prefs.separate_packs = Some(packs);
                    }
                    switch(ui, &mut self.prefs.diagnostics, "Diagnostics");
                });
                let ui = &mut cols[1];
                ui.heading("Launcher");
                ui.label(RichText::new("After Minecraft starts").color(SOFT));
                ui.horizontal_wrapped(|ui| {
                    ui.spacing_mut().item_spacing.x = 18.;
                    for (value, name) in [(Behavior::Stay, "Stay open"), (Behavior::Minimize, "Minimize"), (Behavior::Close, "Close")] {
                        if tab(ui, self.prefs.behavior == value, name).clicked() {
                            self.prefs.behavior = value;
                        }
                    }
                });
                switch(ui, &mut self.prefs.console, "Show game console");
                if button(ui, "Open game console", false).clicked() {
                    self.console.reveal();
                }
                ui.add_space(10.);
                ui.heading("Updates");
                self.updates(ui);
            });
        });
        // Every change is kept at once; a slider is kept when it is let go.
        if !ui.input(|i| i.pointer.any_down()) {
            self.keep_settings();
        }
    }
    fn privacy_page(&mut self, ui: &mut Ui) {
        let was = self.privacy;
        ScrollArea::vertical().show(ui, |ui| {
            ui.set_max_width(620.);
            privacy_switches(ui, &mut self.privacy);
            ui.add_space(6.);
            ui.label(RichText::new("Changes count from the next time you start the game.").color(SOFT));
            if button(ui, "Read the privacy policy", false).clicked() {
                self.open_policy();
            }
        });
        if self.privacy != was && crate::privacy::save(&self.data, self.privacy).is_err() {
            self.privacy = was;
            self.status = "Could not save your privacy settings.".into();
        }
    }
    fn open_policy(&mut self) {
        if webbrowser::open(crate::privacy::POLICY).is_err() {
            self.status = "Could not open goreclient.com/privacy.".into();
        }
    }
    /// Asked once, before the first game. There is no way around it other than an answer.
    fn ask_privacy(&mut self, ctx: &Context) {
        if !self.ask {
            return;
        }
        let (mut done, mut read) = (false, false);
        Modal::new(Id::new("privacy"))
            .backdrop_color(Color32::from_black_alpha(190))
            .frame(Frame::new().inner_margin(24).fill(Color32::from_rgb(13, 5, 6)))
            .show(ctx, |ui| {
                ui.set_width(560.);
                ui.label(RichText::new("Your privacy").font(head(32.)));
                ui.label(RichText::new("Some features send something to us. Turn off what you don't want. Your Microsoft sign-in is never sent to us.").color(SOFT));
                ui.add_space(8.);
                privacy_switches(ui, &mut self.privacy);
                ui.add_space(4.);
                ui.label(RichText::new("You can change this later in Settings, Privacy.").color(SOFT));
                ui.add_space(4.);
                ui.horizontal(|ui| {
                    done = button(ui, "Continue", true).clicked();
                    read = button(ui, "Read the privacy policy", false).clicked();
                });
                if !self.status.is_empty() {
                    ui.label(&self.status);
                }
                let r = ui.min_rect().expand(24.);
                ui.painter().with_clip_rect(r).rect_filled(Rect::from_min_max(pos2(r.left(), r.bottom() - 3.), r.max), 0, RED);
            });
        if read {
            self.open_policy();
        }
        if done {
            match crate::privacy::save(&self.data, self.privacy) {
                Ok(()) => {
                    self.ask = false;
                    self.status.clear();
                }
                Err(_) => self.status = "Could not save your choice. Check that your disk isn't full.".into(),
            }
        }
    }
    /// The settings in one line, to see if anything changed.
    fn snapshot(&self) -> String {
        serde_json::to_string(&self.prefs).unwrap_or_default()
    }
    fn keep_settings(&mut self) {
        let now = self.snapshot();
        if now == self.saved {
            return;
        }
        let kept = self.prefs.save(&self.data).and_then(|_| {
            if self.launch.is_none() { save_startup(&self.data, &self.prefs.startup) } else { Ok(()) }
        });
        // One try per change, so a full disk is reported once.
        self.saved = now;
        if kept.is_err() {
            self.status = "Could not save settings.".into();
        }
    }
    fn accounts_page(&mut self, ui: &mut Ui) {
        ui.horizontal(|ui| {
            if button(ui, "Add account", true).clicked() {
                match Command::new(&self.exe)
                    .arg("--data-dir")
                    .arg(&self.data)
                    .arg("account-add")
                    .stdin(Stdio::null())
                    .stdout(Stdio::null())
                    .stderr(Stdio::null())
                    .creation_flags(0x0800_0000)
                    .spawn()
                {
                    Ok(child) => {
                        self.account = Some(child);
                        self.status = "Complete sign-in in the account window.".into();
                    }
                    Err(_) => self.status = "Could not open the account window.".into(),
                }
            }
        });
        ScrollArea::vertical().show(ui, |ui| {
            if self.players.is_empty() {
                ui.add_space(20.);
                ui.heading("No account yet");
                ui.label(RichText::new("Add the Microsoft account you play Minecraft with.").color(SOFT));
            }
            for (id, name) in self.players.clone() {
                ui.add_space(6.);
                ui.horizontal(|ui| {
                    let on = self.selected.as_ref() == Some(&id);
                    if tab(ui, on, &name).clicked() && !on {
                        if crate::auth::select_account(&self.data, &id).is_ok() {
                            self.accounts();
                            self.status = "Account selected.".into()
                        } else {
                            self.status = "Could not select account.".into()
                        }
                    }
                    ui.add_space(14.);
                    if self.forget.as_ref() == Some(&id) {
                        if button(ui, "Remove from launcher", true).clicked() {
                            if crate::auth::forget_account(&self.data, &id).is_ok() {
                                self.accounts()
                            } else {
                                self.status = "Could not remove account.".into()
                            }
                            self.forget = None;
                        }
                        if button(ui, "Cancel", false).clicked() {
                            self.forget = None;
                        }
                    } else if button(ui, "Remove", false).clicked() {
                        self.forget = Some(id);
                    }
                });
            }
        });
    }
    fn updates(&mut self, ui: &mut Ui) {
        ui.label(RichText::new(concat!("Gore Client Beta ", env!("CARGO_PKG_VERSION"))).color(SOFT));
        if self.supervised {
            #[cfg(all(feature = "gore-bootstrap-owner-release", feature = "gore-future-1710"))]
            {
                let idle = self.idle();
                self.recheck.show(ui, &self.data, idle);
            }
            #[cfg(not(all(feature = "gore-bootstrap-owner-release", feature = "gore-future-1710")))]
            ui.label("Updates are checked when the launcher starts.");
        } else if !cfg!(feature = "gore-slide-preview") && crate::update::configured() && button(ui, "Check for updates", false).clicked() {
            let root = self.data.clone();
            self.job(ui.ctx(), "Checking for updates...", move || {
                Ok(Done::Status(crate::update::check_and_stage(
                    &root,
                    env!("CARGO_PKG_VERSION"),
                )?))
            });
        }
        if button(ui, "Changelog", false).clicked() {
            self.changelog();
        }
        if feedback_configured() && button(ui, "Send feedback", false).clicked() {
            self.feedback();
        }
    }
}
fn privacy_switches(ui: &mut Ui, choice: &mut crate::privacy::Choice) {
    for (on, name, about) in [
        (&mut choice.online, "Online capes and badges", "Other Gore players on your server see your cape and that you use Gore. You also see theirs."),
        (&mut choice.count, "Player count", "Counts you on goreclient.com/stats, without your name."),
        (&mut choice.support, "Support info", "Lets Gore staff see your Minecraft name, version, mods, PC specs and last crash when you need help."),
    ] {
        switch(ui, on, name);
        Frame::new().outer_margin(Margin { left: 30, ..Default::default() }).show(ui, |ui| {
            ui.add(Label::new(RichText::new(about).size(15.).color(SOFT)).wrap());
        });
        ui.add_space(8.);
    }
}
fn mod_row(
    ui: &mut Ui,
    action: &str,
    texture: Option<&TextureHandle>,
    title: &str,
    desc: &str,
    byline: &str,
    id: &str,
    busy: bool,
) -> bool {
    ui.separator();
    let mut install = false;
    ui.push_id(id, |ui| {
        ui.horizontal(|ui| {
            let (icon, _) = ui.allocate_exact_size(Vec2::splat(48.), Sense::hover());
            if let Some(tex) = texture {
                Image::new(tex).paint_at(ui, icon);
            } else {
                let palette = [
                    (92, 16, 20),
                    (58, 22, 24),
                    (70, 44, 34),
                    (44, 38, 36),
                    (74, 12, 30),
                ];
                let (r, g, b) =
                    palette[id.bytes().map(|c| c as usize).sum::<usize>() % palette.len()];
                ui.painter()
                    .rect_filled(icon, 0, Color32::from_rgb(r, g, b));
                label(
                    ui,
                    icon.center(),
                    &title.chars().take(1).collect::<String>(),
                    23.,
                    WHITE,
                );
            }
            ui.allocate_ui_with_layout(
                vec2(ui.available_width() - 184., 68.),
                Layout::top_down(Align::Min),
                |ui| {
                    ui.spacing_mut().item_spacing.y = 2.;
                    ui.add(Label::new(RichText::new(title).font(bold(18.))).truncate());
                    ui.add(Label::new(RichText::new(desc).size(16.).color(SOFT)).truncate());
                    ui.add(
                        Label::new(
                            RichText::new(byline)
                                .size(14.)
                                .color(tint(SOFT, 0.8)),
                        )
                        .truncate(),
                    );
                },
            );
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                ui.add_enabled_ui(!busy, |ui| install = button(ui, action, false).clicked());
                if button(ui, "View", false).clicked() {
                    let _ = webbrowser::open(&format!("https://modrinth.com/mod/{id}"));
                }
            });
        });
    });
    install
}

/// The launcher that is really installed for this profile, if any.
fn installed_release(data: &Path) -> Option<PathBuf> {
    let store = if crate::home::is_home(data) { crate::home::store(data) } else { data.join("updates/gore-bootstrap-v2-vendor-jbr-pylon-no-lighting") };
    let active: serde_json::Value = serde_json::from_reader(File::open(store.join("active.json")).ok()?.take(1 << 20)).ok()?;
    let version = active["version"].as_str().filter(|v| v.bytes().all(|b| b.is_ascii_digit() || b == b'.'))?;
    let exe = store.join("releases").join(version).join("app/gore.exe");
    exe.is_file().then_some(exe)
}
pub fn run(executable: &Path, data: &Path, jar: &Path, supervised: bool) -> Result<()> {
    #[cfg(feature = "gore-future-1710")]
    let mut allow_legacy = executable
        .parent()
        .is_some_and(|b| crate::gore1710_entry::allowed_ui(b, supervised));
    #[cfg(not(feature = "gore-future-1710"))]
    let mut allow_legacy = false;
    let data = std::env::current_dir()?.join(data);
    allow_legacy |= cfg!(feature = "gore-slide-preview") && installed_release(&data).is_some();
    // Unpack the pictures while Windows opens the window.
    let art = std::thread::spawn(slide::Art::load);
    let exe = executable.to_owned();
    let jar = jar.to_owned();
    let options = eframe::NativeOptions {
        viewport: ViewportBuilder::default()
            .with_title("Gore Client Beta")
            .with_icon(gore_app_icon())
            .with_inner_size([slide::W, slide::H])
            .with_min_inner_size([820., 510.])
            .with_resizable(true)
            .with_decorations(false)
            .with_visible(false),
        centered: true,
        // The driver's own wait keeps a whole processor core busy; see `slide/screen.rs`.
        vsync: false,
        persist_window: false,
        ..Default::default()
    };
    eframe::run_native(
        "Gore Client",
        options,
        Box::new(move |cc| {
            let art = art.join().unwrap_or_else(|_| Err(anyhow::anyhow!("pictures")));
            #[cfg(feature = "gore-ui-demo")]
            let art = if std::env::var_os("GORE_UI_PLAIN").is_some() { Err(anyhow::anyhow!("plain look asked for")) } else { art };
            let app = Launcher::new(&cc.egui_ctx, cc.gl.as_ref(), art, exe, data, jar, supervised, allow_legacy)?;
            if supervised {
                let RawWindowHandle::Win32(handle) = cc.window_handle()?.as_raw() else {
                    return Err("No Windows launcher".into());
                };
                if unsafe {
                    windows_sys::Win32::UI::WindowsAndMessaging::IsWindowVisible(
                        handle.hwnd.get() as _
                    )
                } != 0
                {
                    return Err("Launcher visible before READY".into());
                }
                crate::bootstrap_protocol::child_ready(env!("CARGO_PKG_VERSION"))?;
            }
            #[cfg(not(feature = "gore-bootstrap-owner-release"))] // the released launcher has no text window
            unsafe {
                windows_sys::Win32::System::Console::FreeConsole();
            }
            cc.egui_ctx
                .send_viewport_cmd(ViewportCommand::Visible(true));
            Ok(Box::new(app))
        }),
    )
    .map_err(|e| anyhow::anyhow!("Native launcher: {e}"))
}


// Only the desktop launcher's ROOT viewport owns these commands. No global
// shortcuts, display-mode changes, or writes to Minecraft fullscreen settings.
fn launcher_display_key(
    root: bool,
    focused: bool,
    fullscreen: bool,
    event: &Event,
) -> Option<bool> {
    if !root || !focused {
        return None;
    }
    match event {
        Event::Key { key, pressed: true, repeat: false, modifiers, .. } if modifiers.is_none() => {
            match key {
                Key::F11 => Some(!fullscreen),
                Key::Escape if fullscreen => Some(false),
                _ => None,
            }
        }
        _ => None,
    }
}

fn launcher_display_shortcuts(ctx: &Context) {
    let root = ctx.viewport_id() == ViewportId::ROOT;
    let target = ctx.input_mut(|i| {
        let fullscreen = i.viewport().fullscreen == Some(true);
        let focused = i.focused && i.viewport().focused != Some(false);
        let mut target = None;
        i.events.retain(|e| {
            if let Some(on) = launcher_display_key(root, focused, fullscreen, e) {
                target = Some(on);
                false
            } else {
                true
            }
        });
        target
    });
    if let Some(on) = target {
        ctx.send_viewport_cmd(ViewportCommand::Fullscreen(on));
    }
}

fn toggle_launcher_size(ctx: &Context) {
    let command = ctx.input(|i| {
        if i.viewport().fullscreen == Some(true) {
            ViewportCommand::Fullscreen(false)
        } else {
            ViewportCommand::Maximized(!i.viewport().maximized.unwrap_or(false))
        }
    });
    ctx.send_viewport_cmd(command);
}

#[cfg(test)]
mod launcher_display_tests {
    use super::*;

    fn key(key: Key, repeat: bool, modifiers: Modifiers) -> Event {
        Event::Key { key, physical_key: None, pressed: true, repeat, modifiers }
    }

    #[test]
    fn launcher_only_reversible_display_shortcuts() {
        let f11 = key(Key::F11, false, Modifiers::NONE);
        let escape = key(Key::Escape, false, Modifiers::NONE);
        assert_eq!(launcher_display_key(true, true, false, &f11), Some(true));
        assert_eq!(launcher_display_key(true, true, true, &f11), Some(false));
        assert_eq!(launcher_display_key(true, true, false, &escape), None);
        assert_eq!(launcher_display_key(true, true, true, &escape), Some(false));
        assert_eq!(launcher_display_key(false, true, false, &f11), None);
        assert_eq!(launcher_display_key(true, false, true, &f11), None);
        assert_eq!(launcher_display_key(true, true, true, &key(Key::F11, true, Modifiers::NONE)), None);
        assert_eq!(launcher_display_key(true, true, false, &key(Key::F11, false, Modifiers::CTRL)), None);
    }

    #[test]
    fn real_context_handles_maximize_restore_and_fullscreen_exit() {
        let ctx = Context::default();
        for (maximized, fullscreen) in [(false, false), (true, false), (true, true)] {
            let mut input = RawInput::default();
            let root = input.viewports.get_mut(&ViewportId::ROOT).unwrap();
            root.maximized = Some(maximized);
            root.fullscreen = Some(fullscreen);
            let out = ctx.run(input, toggle_launcher_size);
            let commands = &out.viewport_output[&ViewportId::ROOT].commands;
            if fullscreen {
                assert!(matches!(commands.as_slice(), [ViewportCommand::Fullscreen(false)]));
            } else {
                assert!(matches!(commands.as_slice(), [ViewportCommand::Maximized(m)] if *m != maximized));
            }
        }
    }
}



// The borderless launcher has no OS caption or resize grips. Hit-test in
// logical points and let Windows perform sizing, DPI changes and capture.
fn resize_hit(r: Rect, p: Pos2, locked: bool) -> Option<(ResizeDirection, CursorIcon)> {
    if locked || !r.contains(p) {
        return None;
    }
    let (l, t, b, x) = (p.x - r.left(), p.y - r.top(), r.bottom() - p.y, r.right() - p.x);
    if l.min(t).min(b).min(x) > 6. {
        return None;
    }
    use ResizeDirection::*;
    Some(if l <= 13. && t <= 13. {
        (NorthWest, CursorIcon::ResizeNwSe)
    } else if x <= 13. && t <= 13. {
        (NorthEast, CursorIcon::ResizeNeSw)
    } else if l <= 13. && b <= 13. {
        (SouthWest, CursorIcon::ResizeNeSw)
    } else if x <= 13. && b <= 13. {
        (SouthEast, CursorIcon::ResizeNwSe)
    } else if l <= 6. {
        (West, CursorIcon::ResizeHorizontal)
    } else if x <= 6. {
        (East, CursorIcon::ResizeHorizontal)
    } else if t <= 6. {
        (North, CursorIcon::ResizeVertical)
    } else {
        (South, CursorIcon::ResizeVertical)
    })
}

fn launcher_edge_drag(ctx: &Context) {
    let hit = ctx.input(|i| {
        let down = i.pointer.primary_down();
        if down && !i.pointer.primary_pressed() {
            return None;
        }
        let p = if down { i.pointer.press_origin()? } else { i.pointer.hover_pos()? };
        let locked = i.viewport().maximized == Some(true) || i.viewport().fullscreen == Some(true);
        resize_hit(i.screen_rect(), p, locked).map(|(direction, cursor)| (direction, cursor, down))
    });
    if let Some((direction, cursor, down)) = hit {
        ctx.set_cursor_icon(cursor);
        if down {
            ctx.send_viewport_cmd(ViewportCommand::BeginResize(direction));
        }
    }
}

#[cfg(test)]
mod launcher_resize_tests {
    use super::*;

    #[test]
    fn eight_native_grips_at_every_size_and_no_interior_capture() {
        use ResizeDirection::*;
        for (w,h) in [(740.,525.), (904.,576.), (1280.,720.), (1920.,1080.)] {
            let r = Rect::from_min_size(Pos2::ZERO, vec2(w,h));
            for (x,y,dir) in [
                (1.,1.,NorthWest), (w-1.,1.,NorthEast),
                (1.,h-1.,SouthWest), (w-1.,h-1.,SouthEast),
                (1.,h/2.,West), (w-1.,h/2.,East),
                (w/2.,1.,North), (w/2.,h-1.,South),
            ] {
                let p = pos2(x,y);
                assert_eq!(resize_hit(r, p, false).map(|hit| hit.0), Some(dir));
                assert!(resize_hit(r, p, true).is_none());
            }
            for p in [r.center(), pos2(w-32.,38.), pos2(w-66.,38.), pos2(w-100.,38.),
                      pos2(w-144.,38.), pos2(15.,38.), pos2(-1.,h/2.)] {
                assert!(resize_hit(r, p, false).is_none());
            }
        }
    }
}

