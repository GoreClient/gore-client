const STARTUP: [(&str, bool); 10] = [
    ("celeritas", true),
    ("sarcio", true),
    ("async-logger", true),
    ("dynamic-fps", true),
    ("compact-vertices", true),
    ("frame-queue", false),
    ("windows-priority-boost", true),
    ("direct-window", true),
    ("exclusive", true),
    ("skip-alpha-fill", true),
];

type StartupOptions = std::collections::BTreeMap<String, bool>;

fn read_startup(text: &str) -> StartupOptions {
    let mut values = StartupOptions::new();
    for (key, fallback) in STARTUP {
        // Ignore even a saved true value or a direct IPC mutation for unavailable options.
        if key == "sarcio" && !crate::performance::BUNDLES_SARCIO {
            continue;
        }
        values.insert(key.to_owned(), fallback);
    }
    for line in text.lines() {
        if let Some((key, value)) = line
            .trim()
            .strip_prefix("startup.")
            .and_then(|s| s.split_once('='))
        {
            if let Some(entry) = values.get_mut(key) {
                *entry = value.trim().eq_ignore_ascii_case("true");
            }
        }
    }
    values
}

fn startup_path(root: &Path) -> PathBuf {
    root.join("instances/gore/gore-performance.properties")
}

// Patch only known startup keys. Java owns all live feature values and other entries.
fn save_startup(root: &Path, changes: &StartupOptions) -> Result<()> {
    if changes.is_empty() {
        return Ok(());
    }
    let path = startup_path(root);
    let text = match fs::read_to_string(&path) {
        Ok(text) => text,
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => String::new(),
        Err(e) => return Err(e.into()),
    };
    let current = read_startup(&text);
    let pending: StartupOptions = changes
        .iter()
        .filter(|(key, val)| current.get(*key).is_some_and(|old| old != *val))
        .map(|(key, val)| (key.clone(), *val))
        .collect();
    if pending.is_empty() {
        return Ok(());
    }
    let dir = path.parent().context("performance settings directory")?;
    fs::create_dir_all(dir)?;
    let mut file = tempfile::NamedTempFile::new_in(dir)?;
    use std::io::Write;
    for line in text.lines() {
        let key = line
            .trim()
            .strip_prefix("startup.")
            .and_then(|s| s.split_once('='));
        if !key.is_some_and(|(k, _)| pending.contains_key(k)) {
            writeln!(file, "{line}")?;
        }
    }
    for (key, value) in pending {
        writeln!(file, "startup.{key}={value}")?;
    }
    file.as_file().sync_all()?;
    file.persist(path)?;
    Ok(())
}

#[derive(Clone, serde::Deserialize, serde::Serialize)]
#[serde(default)]
struct Selection {
    diagnostics: bool,
    memory: u32,
    behavior: Behavior,
    console: bool,
    separate_packs: Option<bool>,
    startup: StartupOptions,
}

impl Default for Selection {
    fn default() -> Self {
        Self {
            diagnostics: false,
            memory: 4096,
            behavior: Behavior::Stay,
            console: true,
            separate_packs: None,
            startup: StartupOptions::new(),
        }
    }
}

impl Selection {
    fn load(data: &Path) -> Self {
        let mut prefs: Self = File::open(data.join("launcher-settings.json"))
            .ok()
            .and_then(|file| serde_json::from_reader(file.take(4096)).ok())
            .unwrap_or_default();
        // Older clients stored this startup preference alongside in-game modules.
        // Never rewrite that file from the launcher, especially during a running game.
        if prefs.separate_packs.is_none() {
            let path = data.join("instances/gore/config/gore-studio.properties");
            if let Ok(file) = File::open(path) {
                for line in BufReader::new(file.take(1024 * 1024))
                    .lines()
                    .map_while(std::result::Result::ok)
                {
                    if let Some((key, value)) = line.split_once(['=', ':']) {
                        if key.trim() == "PACKS" {
                            prefs.separate_packs = Some(value.trim().eq_ignore_ascii_case("true"));
                        }
                    }
                }
            }
        }
        prefs.startup = read_startup(&fs::read_to_string(startup_path(data)).unwrap_or_default());
        prefs
    }

    fn checked(mut self) -> Self {
        self.memory = self.memory.clamp(1024, 8192);
        self
    }

    fn save(&self, data: &Path) -> Result<()> {
        fs::create_dir_all(data)?;
        let mut file = tempfile::NamedTempFile::new_in(data)?;
        // Startup switches stay in the existing shared properties file.
        let mut prefs = serde_json::to_value(self)?;
        prefs.as_object_mut().unwrap().remove("startup");
        serde_json::to_writer(file.as_file_mut(), &prefs)?;
        file.as_file().sync_all()?;
        file.persist(data.join("launcher-settings.json"))?;
        Ok(())
    }
}

#[derive(Clone, Copy, PartialEq, serde::Deserialize, serde::Serialize)]
#[serde(rename_all = "lowercase")]
enum Behavior {
    Stay,
    Minimize,
    Close,
}

#[derive(Clone, Copy, Default, Eq, PartialEq, serde::Deserialize, serde::Serialize)]
enum GameVersion {
    #[default]
    #[serde(rename = "1.8.9")]
    Gore189,
    #[serde(rename = "1.7.10")]
    Gore1710,
}

#[derive(Clone, Copy, Default, serde::Deserialize, serde::Serialize)]
#[serde(default)]
struct LaunchModes {
    version: GameVersion,
    mods_189: bool,
    mods_1710: bool,
}
impl LaunchModes {
    fn load(data: &Path) -> Self {
        File::open(data.join("launch-modes.json")).ok()
            .and_then(|f| serde_json::from_reader(f.take(1024)).ok()).map(Self::one_switch).unwrap_or_default()
    }
    /// Playing with mods is one choice for both versions. Up to 0.1.28 each had its own: the one of the last version counts.
    fn one_switch(mut self) -> Self {
        let on = self.enabled(self.version);
        (self.mods_189, self.mods_1710) = (on, on);
        self
    }
    fn enabled(self, version: GameVersion) -> bool {
        match version { GameVersion::Gore189 => self.mods_189, GameVersion::Gore1710 => self.mods_1710 }
    }
    fn set(&mut self, data: &Path, version: GameVersion, enabled: bool) -> Result<()> {
        let mut next = *self;
        next.version = version;
        (next.mods_189, next.mods_1710) = (enabled, enabled);
        fs::create_dir_all(data)?;
        let mut file=tempfile::NamedTempFile::new_in(data)?;
        serde_json::to_writer(file.as_file_mut(), &next)?;
        file.as_file().sync_all()?;
        file.persist(data.join("launch-modes.json"))?;
        *self=next;
        Ok(())
    }
}
#[cfg(test)]
#[test]
fn mods_stay_on_in_the_other_version() -> Result<()> {
    let root=tempfile::tempdir()?;
    let mut m=LaunchModes::load(root.path());
    assert!(!m.enabled(GameVersion::Gore189) && !m.enabled(GameVersion::Gore1710));
    m.set(root.path(), GameVersion::Gore189,true)?;
    m.set(root.path(), GameVersion::Gore1710,m.enabled(GameVersion::Gore1710))?;
    let restored=LaunchModes::load(root.path());
    assert!(restored.version==GameVersion::Gore1710 && restored.mods_189 && restored.mods_1710);
    m.set(root.path(), GameVersion::Gore1710,false)?;
    assert!(!LaunchModes::load(root.path()).enabled(GameVersion::Gore189));
    // A file of an older launcher, with one switch for each version.
    fs::write(root.path().join("launch-modes.json"), br#"{"version":"1.8.9","mods_189":true,"mods_1710":false}"#)?;
    assert!(LaunchModes::load(root.path()).enabled(GameVersion::Gore1710));
    Ok(())
}
impl GameVersion {
    fn mods(self) -> crate::user_mods::GameLine {
        match self {
            Self::Gore189 => crate::user_mods::GameLine::Ornithe189,
            Self::Gore1710 => crate::user_mods::GameLine::Ornithe1710,
        }
    }
}

const FEEDBACK_URL: &str = "https://feedback.goreclient.com/";
const CHANGELOG_URL: &str = "https://goreclient.com/changelogs";

fn feedback_configured() -> bool {
    // The default and all review builds stay off until the dedicated form is verified.
    matches!(option_env!("GORE_FEEDBACK_READY"), Some("1"))
}

fn open_custom_mods(data: &Path, version: GameVersion) -> Result<()> {
    let directory = crate::user_mods::directory_for(data, version.mods())?;
    let windows = PathBuf::from(std::env::var_os("SystemRoot").context("locate Windows")?);
    anyhow::ensure!(windows.is_absolute(), "invalid Windows directory");
    Command::new(windows.join("explorer.exe"))
        .arg(directory)
        .stdin(Stdio::null())
        .stdout(Stdio::null())
        .stderr(Stdio::null())
        .spawn()
        .context("open custom mods folder")?;
    Ok(())
}

struct Launch {
    account_return: Option<account_return::Ticket>,
    reopen_accounts: bool,
    child: Child,
    log: PathBuf,
    reader: BufReader<File>,
    pending_record: Vec<u8>,
    running: bool,
    behavior: Behavior,
    custom_mods: bool,
    mods_session_needed: bool,
    // Bounded stderr of the owned play subprocess before the game spawns.
    // Custom-mods launches only; event records are never kept.
    mods_error: String,
}

impl Launch {
    fn start(
        executable: &Path,
        data: &Path,
        jar: &Path,
        selection: Selection,
        account: &str,
        custom_mods: bool,
        game_version: GameVersion,
        legacy_preview: bool,
        join: Option<&str>,
    ) -> Result<Self> {
        anyhow::ensure!(
            !legacy_preview || (cfg!(feature = "gore-1710-celeritas-preview") &&
                game_version == GameVersion::Gore1710),
            "invalid 1.7.10 Performance selection"
        );
        anyhow::ensure!(
            game_version == GameVersion::Gore189 || cfg!(feature = "gore-future-1710"),
            "1.7.10 unavailable in this build"
        );
        let logs = data.join("launcher-logs");
        fs::create_dir_all(&logs)?;
        let (log_file, log) = tempfile::Builder::new()
            .prefix("play-")
            .suffix(".log")
            .tempfile_in(&logs)?
            .keep()?;
        let reader = BufReader::new(File::open(&log)?);
        let mut command = Command::new(executable);
        command.arg("--data-dir").arg(data);
        if game_version == GameVersion::Gore1710 {
            command
                .arg("play-1710")
                .arg("--memory-mib")
                .arg(selection.memory.to_string())
                .args(["--account", account]);
            if legacy_preview {
                command.arg("--performance-preview");
            }
        } else {
            command
                .args(["play", "--mod-jar"])
                .arg(jar)
                .arg("--memory-mib")
                .arg(selection.memory.to_string())
                .args([
                    "--auth-provider",
                    "legacy",
                    "--auth-ui",
                    "auto",
                    "--account",
                    account,
                ]);
        }
        command
            .stdin(Stdio::null())
            .stdout(Stdio::null())
            .stderr(log_file)
            .creation_flags(0x0800_0000); // CREATE_NO_WINDOW
        if custom_mods {
            command.arg("--trust-custom-mods");
        }
        if let Some(server) = join {
            crate::quick_join::split(server)?;
            command.args(["--join", server.trim()]);
        }
        if game_version == GameVersion::Gore189 {
            if let Some(separate) = selection.separate_packs {
                command.env("GORE_SEPARATE_PACKS", separate.to_string());
            }
            if selection.diagnostics {
                command.arg("--diagnostics");
            }
            save_startup(data, &selection.startup)?;
        }
        // This flag only offers a UI route back. Launch remains available even
        // if the local cue cannot be created or the launcher will close.
        let account_return = account_return::Ticket::offer(
            &mut command, &logs, selection.behavior != Behavior::Close,
        );
        let child = command.spawn().context("start Gore Client")?;
        Ok(Self {
            account_return,
            reopen_accounts: false,
            child,
            log,
            reader,
            pending_record: Vec::new(),
            running: false,
            behavior: selection.behavior,
            custom_mods,
            mods_session_needed: false,
            mods_error: String::new(),
        })
    }

    fn update(&mut self, view: &mut String, console: &mut GameConsole) -> bool {
        let exit = self.child.try_wait();
        // Only the owned play subprocess can announce its game log; never tail
        // the launcher log, which also contains authentication activity.
        if !self.running {
            loop {
                match self.reader.read_until(b'\n', &mut self.pending_record) {
                    Ok(0) | Err(_) => break,
                    Ok(_) if self.pending_record.last() != Some(&b'\n') => break,
                    Ok(_) => {}
                }
                let record = std::mem::take(&mut self.pending_record);
                let Ok(line) = std::str::from_utf8(&record) else {
                    continue;
                };
                if self.custom_mods && line.trim_end() == "event=custom_mods_saved_session_needed" {
                    self.mods_session_needed = true;
                }
                if self.custom_mods && !line.starts_with("event=") && self.mods_error.len() < 4096 {
                    self.mods_error.push_str(line);
                }
                if let Some((pid, log)) = line
                    .trim_end()
                    .strip_prefix("event=game_spawned pid=")
                    .and_then(|value| value.split_once(" log="))
                {
                    if pid.parse::<u32>().is_ok() {
                        if console.set_source(Path::new(log)).is_err() {
                            console.mark_unavailable();
                        }
                        update(
                            view,
                            "playing",
                            if self.custom_mods {
                                "Minecraft is running with custom mods."
                            } else {
                                "Minecraft is running."
                            },
                        );
                        self.running = true;
                        break;
                    }
                }
            }
        }
        match exit {
            Ok(Some(exit)) => {
                self.reopen_accounts = self.account_return.as_ref()
                    .is_some_and(|ticket| ticket.requested(self.running, exit.success()));
                if exit.success() {
                    update(view, "idle", "Minecraft closed.");
                } else if self.mods_session_needed {
                    update(
                        view,
                        "error",
                        "Your saved Minecraft session needs sign-in. Use Accounts or normal Launch, then try Launch with mods again.",
                    );
                } else if self.custom_mods {
                    // Before the game spawns the console has no game log, so the
                    // status line is the only place the player can see why.
                    let reason = match (self.running, mods_failure(&self.mods_error)) {
                        (false, Some(reason)) => format!("Mods launch stopped: {reason} "),
                        _ => "Custom launch failed. Check the folder for JARs compatible with the selected version or use Launch without custom mods. ".into(),
                    };
                    update(view, "error", &format!("{reason}Log: {}", self.log.display()));
                } else {
                    update(
                        view,
                        "error",
                        &format!(
                            "Could not start or run Minecraft. Log saved at {}",
                            self.log.display()
                        ),
                    );
                }
                return false;
            }
            Err(_) => {
                update(
                    view,
                    "error",
                    &format!(
                        "Lost track of Minecraft. Log saved at {}",
                        self.log.display()
                    ),
                );
                return false;
            }
            Ok(None) => {}
        }
        true
    }
}

/// Summarize the play subprocess's own anyhow report (`Error: ...` plus its
/// first cause). Bounded, single line, control characters removed.
fn mods_failure(text: &str) -> Option<String> {
    let mut lines = text.lines().map(str::trim);
    let outer = lines.by_ref().find_map(|line| line.strip_prefix("Error: "))?.trim();
    let mut summary = outer.to_owned();
    if lines.by_ref().any(|line| line == "Caused by:") {
        if let Some(cause) = lines.find(|line| !line.is_empty()) {
            let cause = cause
                .split_once(": ")
                .filter(|(n, _)| !n.is_empty() && n.bytes().all(|b| b.is_ascii_digit()))
                .map_or(cause, |(_, rest)| rest);
            summary.push_str(if summary.ends_with('.') { " " } else { ": " });
            summary.push_str(cause);
        }
    }
    let mut summary: String = summary.chars().filter(|c| !c.is_control()).take(400).collect();
    if summary.is_empty() {
        return None;
    }
    if !summary.ends_with('.') {
        summary.push('.');
    }
    Some(summary)
}

#[cfg(test)]
#[test]
fn custom_mods_failure_reason_is_shown_without_events() {
    let staged = "Error: check local mod \"mod-legacyforge-x.jar\"\n\nCaused by:\n    Each Forge entry must declare Minecraft 1.8.9\n";
    assert_eq!(mods_failure(staged).as_deref(), Some("check local mod \"mod-legacyforge-x.jar\": Each Forge entry must declare Minecraft 1.8.9."));
    let missing = "Error: feature needs core (declared [1.0,)). Add the matching Forge 1.8.9 JARs in Mods or choose Normal.\n";
    assert_eq!(mods_failure(missing).as_deref(), Some("feature needs core (declared [1.0,)). Add the matching Forge 1.8.9 JARs in Mods or choose Normal."));
    let offline = "Error: Forge support needs a first download from Modrinth. Retry online or choose Normal.\n\nCaused by:\n    error sending request\n";
    assert_eq!(mods_failure(offline).as_deref(), Some("Forge support needs a first download from Modrinth. Retry online or choose Normal. error sending request."));
    assert_eq!(mods_failure("Error: outer\n\nCaused by:\n    0: first\n    1: second\n").as_deref(), Some("outer: first."));
    assert!(mods_failure("").is_none());
    assert!(mods_failure("Error: \n").is_none());
}

pub(crate) fn separate_packs(instance: &Path) -> Option<bool> {
    if !instance.ends_with("instances/gore") {
        return None;
    }
    if let Ok(value) = std::env::var("GORE_SEPARATE_PACKS") {
        if let Ok(separate) = value.parse() {
            return Some(separate);
        }
    }
    Selection::load(instance.parent()?.parent()?).separate_packs
}

fn choose_custom_jar(owner: windows_sys::Win32::Foundation::HWND) -> Result<Option<PathBuf>> {
    use std::{ffi::OsString, mem::size_of, os::windows::ffi::OsStringExt};
    use windows_sys::Win32::UI::Controls::Dialogs::{
        CommDlgExtendedError, GetOpenFileNameW, OFN_DONTADDTORECENT, OFN_EXPLORER,
        OFN_FILEMUSTEXIST, OFN_HIDEREADONLY, OFN_NOCHANGEDIR, OFN_NODEREFERENCELINKS,
        OFN_PATHMUSTEXIST, OPENFILENAMEW,
    };
    let filter: Vec<u16> = "Minecraft mod JAR\0*.jar\0\0".encode_utf16().collect();
    let title: Vec<u16> = "Import a Minecraft mod JAR\0".encode_utf16().collect();
    let mut name = vec![0_u16; 32_768];
    let mut dialog = OPENFILENAMEW {
        lStructSize: size_of::<OPENFILENAMEW>() as u32,
        hwndOwner: owner,
        lpstrFilter: filter.as_ptr(),
        lpstrFile: name.as_mut_ptr(),
        nMaxFile: name.len() as u32,
        nFilterIndex: 1,
        lpstrTitle: title.as_ptr(),
        Flags: OFN_DONTADDTORECENT
            | OFN_EXPLORER
            | OFN_FILEMUSTEXIST
            | OFN_HIDEREADONLY
            | OFN_NOCHANGEDIR
            | OFN_NODEREFERENCELINKS
            | OFN_PATHMUSTEXIST,
        ..Default::default()
    };
    if unsafe { GetOpenFileNameW(&mut dialog) } == 0 {
        anyhow::ensure!(
            unsafe { CommDlgExtendedError() } == 0,
            "the Windows mod file picker could not open"
        );
        return Ok(None);
    }
    let end = name
        .iter()
        .position(|unit| *unit == 0)
        .context("invalid local selection")?;
    anyhow::ensure!(end > 0, "empty local selection");
    Ok(Some(PathBuf::from(OsString::from_wide(&name[..end]))))
}
