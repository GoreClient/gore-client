//! One set of settings for every way to play: 1.8.9 and 1.7.10, with and without the player's mods.
//! Runs before each Play, under the existing per-root launcher.lock, so no game has these files open.
//! Each version keeps its own files. What changed since the last look in the other version is brought
//! into the one that starts now. No JVM config, mods or account state here.
use anyhow::{Context, Result, ensure};
use sha2::{Digest, Sha256};
use std::{
    collections::{BTreeMap, BTreeSet},
    io::{Read, Write},
    path::{Path, PathBuf},
    sync::OnceLock,
    time::SystemTime,
};
use tempfile::NamedTempFile;
#[cfg(windows)]
#[allow(dead_code)]
mod custody {
    include!("vendor_jbr_windows.inc.rs");
}
#[path = "shared_formats.rs"]
mod formats;
use formats::{Options, Props};

const STATE: &str = "gore-shared-settings-v2.json";
const BACKUPS: &str = "gore-settings-before-sharing";
pub(crate) const GAMES: [&str; 2] = [
    "instances/gore",
    "gore-1710-performance-018-v1/home/Desktop/gore-client-1710/runtime/instances/gore-1710/game",
];
/// Up to 0.1.20 1.7.10 played with mods in this folder. Its settings count until the first sharing.
const OLD_LEGACY: &str = "gore-1710-layout-v1/home/Desktop/gore-client-1710/runtime/instances/gore-1710/game";
const LIMIT: u64 = 1_048_576;
/// No setting accepts this. It keeps a doubtful one out of the sharing.
const DAMAGED: &str = "\0";
const MODERN: usize = 0;
const LEGACY: usize = 1;

#[derive(Clone, Copy)]
pub(crate) enum Edition {
    Modern,
    Legacy,
}

type Values = BTreeMap<String, String>;

#[derive(Clone, Debug, PartialEq, Eq, PartialOrd, Ord)]
enum File {
    Options,
    Studio,
    Hud,
    Performance,
    Filters,
    Packs(u8),
    Sprint,
    Visibility,
    Support,
    Online,
    Count,
    Cape(String),
    Waypoints,
    Servers,
    Blocked,
    Marked,
}
use File::*;

impl File {
    fn path(&self, edition: usize) -> String {
        let gore = |old: &str, new: &str| if edition == MODERN { format!("config/{old}") } else { format!("config/gore-1710/{new}") };
        match self {
            Options => "options.txt".into(),
            Servers => "servers.dat".into(),
            // Both versions write this one here.
            Visibility => "config/gore-cosmetics-visibility.txt".into(),
            Support => "config/gore-support.txt".into(),
            Online => "config/gore-online.txt".into(),
            Count => "config/gore-count.txt".into(),
            Performance if edition == MODERN => "gore-performance.properties".into(),
            Performance => "config/gore-1710/performance.properties".into(),
            Studio => gore("gore-studio.properties", "studio.properties"),
            Hud => gore("gore-hud.properties", "hud.properties"),
            Filters => gore("gore-chat-filters.properties", "chat-filters.properties"),
            Packs(n) => gore(&format!("gore-packs-{n}.properties"), &format!("packs-{n}.properties")),
            Sprint => gore("gore-toggle-sprint.txt", "toggle-sprint.txt"),
            Cape(id) => gore(&format!("gore-public-cape-{id}.txt"), &format!("public-cape-{id}.txt")),
            Waypoints => gore("gore-waypoints.tsv", "waypoints.tsv"),
            Blocked => gore("gore-party-blocks.txt", "party-blocks.txt"),
            Marked => gore("gore-team-marks.txt", "team-marks.txt"),
        }
    }
    /// What the games accept, less some room for the date line they add.
    fn limit(&self) -> usize {
        match self {
            Hud => 8192 - 128,
            Blocked | Marked => 8192,
            Filters | Performance => 65536 - 128,
            Waypoints => 65536,
            _ => LIMIT as usize - 128,
        }
    }
    /// How many players the games keep in each list.
    fn players(&self) -> Option<usize> {
        match self {
            Blocked => Some(40),
            Marked => Some(64),
            _ => None,
        }
    }
    fn label(&self) -> String {
        match self {
            Cape(id) => format!("cape-{id}"),
            other => format!("{other:?}").to_ascii_lowercase(),
        }
    }
}

// ---- What is shared, and what the games accept -------------------------------------------------

struct Range {
    initial: i32,
    low: i32,
    high: i32,
    color: bool,
}
impl Range {
    fn new(p: &[&str]) -> Self {
        let n = |i: usize| p[i].parse().expect("shared settings table");
        Self { initial: n(0), low: n(1), high: n(2), color: p[3] == "1" }
    }
    fn accepts(&self, text: &str) -> bool {
        whole(text).is_some_and(|v| if self.color { color(v) } else { (self.low..=self.high).contains(&v) })
    }
}
struct Widget {
    place: [usize; 2],
    formats: i32,
}
#[derive(Default)]
struct Table {
    switches: BTreeMap<String, [bool; 2]>,
    fields: BTreeMap<String, (String, Range)>,
    widgets: BTreeMap<String, Widget>,
    options: BTreeMap<String, Range>,
    keys: BTreeMap<String, String>,
}
fn table() -> &'static Table {
    static TABLE: OnceLock<Table> = OnceLock::new();
    TABLE.get_or_init(|| {
        let mut t = Table::default();
        for line in include_str!("../shared-settings.tsv").lines() {
            let p: Vec<&str> = line.split(' ').collect();
            match p[0] {
                "M" => _ = t.switches.insert(p[1].into(), [p[2] == "true", p[3] == "true"]),
                "F" => {
                    let (name, _) = p[1].split_once('.').expect("shared settings table");
                    // The rows of the vanilla HUD have another name in the 1.7.10 file.
                    let name = if name == "VANILLA_HUD" { "VANILLA_ROWS" } else { name };
                    t.fields.insert(p[1].into(), (format!("{name}.{}", p[2]), Range::new(&p[3..])));
                }
                "W" => {
                    let n = |i: usize| p[i].parse().expect("shared settings table");
                    t.widgets.insert(p[1].into(), Widget { place: [n(2), n(3)], formats: n(4) as i32 });
                }
                "O" => _ = t.options.insert(p[1].into(), Range::new(&p[2..])),
                "K" => _ = t.keys.insert(p[1].into(), p[2].into()),
                _ => {}
            }
        }
        t
    })
}
/// The layouts of the in-game HUD, in the order of the numbers in the studio file.
const LAYOUTS: [&str; 6] = ["STANDARD", "PVP", "DIAGNOSTICS", "FOUR", "FIVE", "SIX"];
/// Name, 1.8.9 key, 1.7.10 key. Switches are on and per cents 100 unless the file says otherwise.
const PERFORMANCE: [(&str, &str); 11] = [
    ("hudBatching", "hudBatching"),
    ("blockEntityCulling", "blockEntityCulling"),
    ("singleClear", "singleClear"),
    ("skipGlErrors", "skipGlErrors"),
    ("fastLeaves", "max-fps.fastLeaves"),
    ("distantShadows", "max-fps.distantShadows"),
    ("ambientParticles", "max-fps.ambientParticles"),
    ("insetSmoothLighting", "insetSmoothLighting"),
    ("startup.vulkan", "startup.vulkan"), // Vulkan or OpenGL
    ("worldScale", "worldScale"),
    ("tallGrass", "tallGrass"),
];
const CAPES: [&str; 11] = ["off", "bloodline", "ember", "ash", "classic", "ketchup", "coach", "freewave", "grapes", "bleood", "gore"];

/// A number as the games write it: no plus sign, no zeros in front.
fn whole(text: &str) -> Option<i32> {
    text.parse::<i32>().ok().filter(|v| v.to_string() == text)
}
fn color(v: i32) -> bool {
    v as u32 >> 24 == 255 || (0..=5).contains(&v)
}
fn within(text: &str, low: i32, high: i32) -> bool {
    whole(text).is_some_and(|v| (low..=high).contains(&v))
}
fn switch(text: &str) -> bool {
    matches!(text, "true" | "false")
}
/// Text the player typed. The games refuse formatting codes and control characters.
fn typed(text: &str, most: usize) -> bool {
    text.encode_utf16().count() <= most && !text.chars().any(|c| c == '§' || c.is_control() || c as u32 > 0xffff)
}
fn pack_name(name: &str) -> bool {
    !name.is_empty() && name != "." && name != ".." && name.encode_utf16().count() <= 255
        && !name.contains(['/', '\\', ':']) && !name.chars().any(char::is_control)
}
fn pack_list(text: &str) -> Option<Vec<String>> {
    let names: Vec<String> = serde_json::from_str(text).ok()?;
    let unique: BTreeSet<_> = names.iter().collect();
    (names.len() <= 512 && unique.len() == names.len() && names.iter().all(|n| pack_name(n))).then_some(names)
}
/// ASCII only: the games read options.txt in the system's own character set.
fn json_ascii(names: &[String]) -> String {
    let mut out = String::new();
    for c in serde_json::to_string(names).unwrap_or_default().chars() {
        if c.is_ascii() {
            out.push(c);
        } else {
            for unit in c.encode_utf16(&mut [0; 2]) {
                out.push_str(&format!("\\u{unit:04x}"));
            }
        }
    }
    out
}
fn key_code(text: &str) -> bool {
    // Both clients store LWJGL 2 numbers. Leave out codes that only one keyboard layer knows. Mouse = button - 100.
    matches!(
        whole(text),
        Some(-100..=-85 | 0..=83 | 87 | 88 | 100..=105 | 112 | 113 | 121 | 123 | 125 | 141 | 144..=150 | 156 | 157
            | 167 | 179 | 181 | 183 | 184 | 196 | 197 | 199..=201 | 203 | 205 | 207..=211 | 218..=223)
    )
}

const BINDS: [&str; 32] = [
    "attack", "use", "forward", "left", "back", "right", "jump", "sneak", "sprint", "drop", "inventory", "chat",
    "playerlist", "pickItem", "command", "screenshot", "togglePerspective", "smoothCamera", "fullscreen", "hotbar.1",
    "hotbar.2", "hotbar.3", "hotbar.4", "hotbar.5", "hotbar.6", "hotbar.7", "hotbar.8", "hotbar.9",
    "streamStartStop", "streamPauseUnpause", "streamCommercial", "streamToggleMic",
];
const BIND_DEFAULTS: [i32; 32] = [
    -100, -99, 17, 30, 31, 32, 57, 42, 29, 16, 18, 20, 15, -98, 53, 60, 63, 0, 87, 2, 3, 4, 5, 6, 7, 8, 9, 10, 64, 65, 0, 0,
];
/// Minecraft's own options that mean the same in both versions, with the value of a new game. Not here: fullscreen and
/// fboEnable, which both clients set themselves at every start.
const VANILLA: [(&str, &str); 38] = [
    ("mouseSensitivity", "0.5"),
    ("invertYMouse", "false"),
    ("fov", "0.0"),
    ("gamma", "0.0"),
    ("saturation", "0.0"),
    ("renderDistance", "12"),
    ("guiScale", "0"),
    ("particles", "0"),
    ("bobView", "true"),
    ("anaglyph3d", "false"),
    ("maxFps", "260"),
    ("difficulty", "2"),
    ("fancyGraphics", "true"),
    ("ao", "2"),
    ("renderClouds", "true"),
    ("resourcePacks", "[]"),
    ("lang", "en_US"),
    ("chatVisibility", "0"),
    ("chatColors", "true"),
    ("chatLinks", "true"),
    ("chatLinksPrompt", "true"),
    ("chatOpacity", "1.0"),
    ("chatHeightFocused", "1.0"),
    ("chatHeightUnfocused", "0.44366196"),
    ("chatScale", "1.0"),
    ("chatWidth", "1.0"),
    ("enableVsync", "false"),
    ("hideServerAddress", "false"),
    ("advancedItemTooltips", "false"),
    ("heldItemTooltips", "true"),
    ("pauseOnLostFocus", "true"),
    ("touchscreen", "false"),
    ("showInventoryAchievementHint", "true"),
    ("mipmapLevels", "4"),
    ("forceUnicodeFont", "false"),
    ("soundCategory_master", "1.0"),
    ("soundCategory_music", "1.0"),
    ("soundCategory_record", "1.0"),
];
const SOUNDS: [&str; 6] = ["weather", "block", "hostile", "neutral", "player", "ambient"];

fn vanilla_default(name: &str) -> Option<String> {
    if let Some(bind) = name.strip_prefix("key_key.") {
        let at = BINDS.iter().position(|b| *b == bind)?;
        return BIND_DEFAULTS.get(at).map(i32::to_string);
    }
    if name.strip_prefix("soundCategory_").is_some_and(|s| SOUNDS.contains(&s)) {
        return Some("1.0".into());
    }
    VANILLA.iter().find(|(k, _)| *k == name).map(|(_, v)| (*v).into())
}
fn vanilla_names() -> impl Iterator<Item = String> {
    VANILLA.iter().map(|(k, _)| (*k).to_owned())
        .chain(SOUNDS.iter().map(|s| format!("soundCategory_{s}")))
        .chain(BINDS.iter().map(|b| format!("key_key.{b}")))
}
fn vanilla_valid(name: &str, v: &str) -> bool {
    if name.starts_with("key_") {
        return key_code(v);
    }
    let number = |low: f32, high: f32| {
        v.len() <= 32 && v.parse::<f32>().is_ok_and(|x| x.is_finite() && (low..=high).contains(&x))
    };
    match name {
        "fov" => number(-1.0, 1.0),
        "mouseSensitivity" | "gamma" | "saturation" | "chatOpacity" | "chatHeightFocused" | "chatHeightUnfocused"
        | "chatScale" | "chatWidth" => number(0.0, 1.0),
        "renderDistance" => within(v, 2, 32),
        "guiScale" | "difficulty" => within(v, 0, 3),
        "particles" | "ao" | "chatVisibility" => within(v, 0, 2),
        "mipmapLevels" => within(v, 0, 4),
        "maxFps" => within(v, 10, 1000),
        "renderClouds" => matches!(v, "true" | "false" | "fast"),
        "lang" => v.split_once('_').is_some_and(|(a, b)| {
            (2..=3).contains(&a.len()) && a.bytes().all(|c| c.is_ascii_lowercase())
                && b.len() == 2 && b.bytes().all(|c| c.is_ascii_uppercase())
        }),
        "resourcePacks" => pack_list(v).is_some(),
        _ if name.starts_with("soundCategory_") => number(0.0, 1.0),
        _ => switch(v),
    }
}

/// `hud.1.CPS.scale` in parts: layout, widget, field.
fn hud_key(key: &str) -> Option<(&str, &str, &str)> {
    let mut parts = key.strip_prefix("s.hud.")?.splitn(3, '.');
    Some((parts.next()?, parts.next()?, parts.next()?))
}
/// Studio settings that are no mod switch, mod field or key.
const SINGLES: [&str; 8] = ["left", "reduceMotion", "goreFont", "menuTheme", "sunColor", "hannahColor", "discordPresence", "crosshair.pixel"];
fn valid(key: &str, v: &str) -> bool {
    let t = table();
    if let Some((_, widget, field)) = hud_key(key) {
        return match field {
            "pos" => v.split_once(',').is_some_and(|(x, y)| within(x, 0, 8192) && within(y, 0, 8192)),
            "scale" => within(v, 50, 250),
            "bg" => within(v, 0, 100),
            "color" => whole(v).is_some_and(color),
            "format" => t.widgets.get(widget).is_some_and(|w| within(v, 0, w.formats)),
            "divider" => within(v, 0, 3),
            "hideSeconds" => within(v, 0, 30),
            "shadow" => switch(v),
            "caption" => typed(v, if widget == "CPS" { 12 } else { 64 }),
            option => t.options.get(&format!("{widget}.{option}")).is_some_and(|r| r.accepts(v)),
        };
    }
    let (kind, name) = key.split_once('.').unwrap_or((key, ""));
    match kind {
        "o" => vanilla_valid(name, v),
        "s" if name == "menuTheme" => whole(v).is_some_and(|n| (0..=2).contains(&n)),
        "s" if matches!(name, "sunColor" | "hannahColor") => whole(v).is_some_and(color),
        "s" if name == "crosshair.pixel" => v.len() == 225 && v.bytes().all(|c| matches!(c, b'0' | b'1')),
        "s" if name.starts_with("keys.") => key_code(v),
        "s" => t.fields.get(name).map_or_else(|| switch(v), |(_, r)| r.accepts(v)),
        "h" if name == "active" => LAYOUTS.contains(&v),
        "h" if name.starts_with("name.") => !v.trim().is_empty() && v.trim() == v && typed(v, 20),
        "p" if name == "worldScale" => matches!(v, "100" | "75" | "50" | "35"),
        "p" if name == "tallGrass" => matches!(v, "100" | "50" | "0"),
        "h" | "p" => switch(v),
        "c" => v.strip_prefix("v2:").is_some_and(|r| {
            let b = r.as_bytes();
            b.len() >= 2 && matches!(b[0], b'0'..=b'2') && matches!(b[1], b'0' | b'1') && typed_rule(&r[2..])
        }),
        "k" => pack_list(v).is_some(),
        "t" if matches!(name, "sprint" | "online" | "count") => matches!(v, "on" | "off"),
        "t" if name.starts_with("cape.") => CAPES.contains(&v),
        "t" => !v.is_empty() && v.len() <= 24 && v.starts_with(|c: char| c.is_ascii_lowercase())
            && v.bytes().all(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || matches!(c, b'_' | b'-')),
        "x" => v.len() == 64,
        _ => false,
    }
}
fn typed_rule(text: &str) -> bool {
    text.encode_utf16().count() <= 256 && !text.chars().any(|c| matches!(c, '\n' | '\r' | '\u{85}' | '\u{2028}' | '\u{2029}'))
}
/// The value of a player who never touched the setting. None: normally not in the file at all.
fn initial(edition: usize, key: &str) -> Option<String> {
    let t = table();
    if let Some((_, widget, field)) = hud_key(key) {
        return match field {
            "pos" => Some(first_place(widget)),
            "scale" => Some("100".into()),
            "shadow" => Some((widget != "MEDIA").to_string()),
            "bg" if widget == "MEDIA" => Some("50".into()),
            "caption" => Some(String::new()),
            "color" | "bg" | "format" | "divider" | "hideSeconds" => Some("0".into()),
            option => t.options.get(&format!("{widget}.{option}")).map(|r| r.initial.to_string()),
        };
    }
    let (kind, name) = key.split_once('.').unwrap_or((key, ""));
    match kind {
        "o" => vanilla_default(name),
        "s" if name == "discordPresence" => Some("true".into()),
        "s" if name == "menuTheme" => Some("0".into()),
        "s" if name == "sunColor" => Some("-2574996".into()),
        "s" if name == "hannahColor" => Some("-2913632".into()),
        "s" if name == "crosshair.pixel" => Some((0..225).map(|i| {
            let (x, y) = (i % 15, i / 15);
            if (x == 7 && (4..11).contains(&y)) || (y == 7 && (4..11).contains(&x)) { '1' } else { '0' }
        }).collect()),
        "s" => name.strip_prefix("keys.").and_then(|k| t.keys.get(k).cloned())
            .or_else(|| t.fields.get(name).map(|(_, r)| r.initial.to_string()))
            .or_else(|| t.switches.get(name).map(|d| d[edition].to_string()))
            .or_else(|| Some("false".into())),
        "h" if name == "active" => Some("STANDARD".into()),
        "h" if name == "name.STANDARD" => Some("Default".into()),
        "h" if name.starts_with("name.") => None,
        "h" => Some("false".into()),
        "p" if matches!(name, "worldScale" | "tallGrass") => Some("100".into()),
        "p" => Some("true".into()),
        _ => None,
    }
}
/// Where 1.8.9 puts a widget that was never moved. 1.7.10 leaves the place out and lines them up itself.
fn first_place(widget: &str) -> String {
    if widget == "PARTY" {
        return "160,8".into(); // several lines, so it starts beside the column
    }
    if widget == "MEDIA" {
        return "8192,1".into(); // the right edge
    }
    let place = |name: &str| table().widgets.get(name).map(|w| w.place[MODERN]);
    let at = place(widget).unwrap_or(0);
    // The first column is full at this one, the rest goes beside it.
    if let Some(second) = place("HEALTH").filter(|s| at >= *s) {
        return format!("160,{}", 68 + 12 * (at - second));
    }
    format!("8,{}", 8 + 12 * at)
}
/// Settings that a game takes out of its file to mean "back to normal" or "deleted".
fn removable(key: &str) -> bool {
    match hud_key(key) {
        Some((_, _, field)) => field.bytes().all(|c| c.is_ascii_uppercase() || c.is_ascii_digit() || c == b'_'),
        None => key.starts_with("c.") || (key.starts_with("h.name.") && key != "h.name.STANDARD"),
    }
}
/// A HUD layout only makes sense as a whole, so the first sharing never mixes two of them.
fn hud(key: &str) -> bool {
    key.starts_with("h.") || key.starts_with("s.hud.")
}
fn home(edition: usize, key: &str) -> File {
    let (kind, name) = key.split_once('.').unwrap_or((key, ""));
    match kind {
        "o" => Options,
        "s" => Studio,
        "h" => Hud,
        // On 1.7.10 this one is a module of the Studio.
        "p" if edition == LEGACY && name == "insetSmoothLighting" => Studio,
        "p" => Performance,
        "c" => Filters,
        "k" => Packs(name.parse().unwrap_or(0)),
        "t" if name == "sprint" => Sprint,
        "t" if name == "visibility" => Visibility,
        "t" if name == "support" => Support,
        "t" if name == "online" => Online,
        "t" if name == "count" => Count,
        "t" => Cape(name.trim_start_matches("cape.").into()),
        _ if name == "servers" => Servers,
        _ if name == "blocked" => Blocked,
        _ if name == "marked" => Marked,
        _ => Waypoints,
    }
}

// ---- One version's files -----------------------------------------------------------------------

enum Doc {
    Options(Options),
    Props(Props),
    Raw(Vec<u8>),
}
struct Found {
    /// What was on disk at the version's own path. None when it came from the old folder or is new.
    raw: Option<Vec<u8>>,
    doc: Doc,
    changed: SystemTime,
}
struct Side {
    edition: usize,
    game: PathBuf,
    files: BTreeMap<File, Found>,
    /// Damaged or from a much older version: neither read nor written.
    broken: BTreeSet<File>,
    values: Values,
    blocked: BTreeSet<String>,
}

fn read(path: &Path) -> Result<Option<(Vec<u8>, SystemTime)>> {
    let meta = match std::fs::symlink_metadata(path) {
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => return Ok(None),
        Err(e) => return Err(e.into()),
        Ok(meta) => meta,
    };
    ensure!(meta.is_file() && meta.len() <= LIMIT, "invalid settings file");
    #[cfg(windows)]
    let f = custody::held_file(path)?;
    #[cfg(not(windows))]
    let f = std::fs::File::open(path)?;
    let mut raw = Vec::new();
    f.take(LIMIT + 1).read_to_end(&mut raw)?;
    ensure!(raw.len() as u64 <= LIMIT, "oversize file");
    Ok(Some((raw, meta.modified().unwrap_or(SystemTime::UNIX_EPOCH))))
}
fn replace(path: &Path, expected: Option<&[u8]>, bytes: &[u8]) -> Result<()> {
    ensure!(bytes.len() as u64 <= LIMIT, "oversize merged file");
    let mut tmp = NamedTempFile::new_in(path.parent().context("settings parent")?)?;
    tmp.write_all(bytes)?;
    tmp.as_file().sync_all()?;
    ensure!(
        read(path)?.as_ref().map(|(b, _)| &b[..]) == expected,
        "settings changed concurrently"
    );
    if expected.is_some() {
        tmp.persist(path)?;
    } else {
        tmp.persist_noclobber(path)?;
    }
    Ok(())
}
fn hash(bytes: &[u8]) -> String {
    format!("{:x}", Sha256::digest(bytes))
}
/// Account folders of the capes: the same 32 characters in both versions.
fn capes(game: &Path, edition: usize) -> Vec<String> {
    let (dir, start) = if edition == MODERN { ("config", "gore-public-cape-") } else { ("config/gore-1710", "public-cape-") };
    let Ok(entries) = std::fs::read_dir(game.join(dir)) else { return Vec::new() };
    let mut found: Vec<String> = entries.flatten()
        .filter_map(|e| Some(e.file_name().to_str()?.strip_prefix(start)?.strip_suffix(".txt")?.to_owned()))
        .filter(|id| id.len() == 32 && id.bytes().all(|c| matches!(c, b'0'..=b'9' | b'a'..=b'f')))
        .collect();
    found.sort();
    found.truncate(32);
    found
}
fn all_files(capes: &BTreeSet<String>) -> Vec<File> {
    let mut all = vec![Options, Studio, Hud, Performance, Filters, Sprint, Visibility, Support, Online, Count, Waypoints, Servers, Blocked, Marked];
    all.extend((1..=4).map(Packs));
    all.extend(capes.iter().cloned().map(Cape));
    all
}

impl Side {
    fn open(edition: usize, game: PathBuf, old: Option<&Path>, files: &[File]) -> Self {
        let mut side = Self { edition, game, files: BTreeMap::new(), broken: BTreeSet::new(), values: Values::new(), blocked: BTreeSet::new() };
        for file in files {
            match side.load(file, old) {
                Ok(Some(found)) => _ = side.files.insert(file.clone(), found),
                Ok(None) => {}
                Err(_) => _ = side.broken.insert(file.clone()),
            }
        }
        side
    }
    fn load(&self, file: &File, old: Option<&Path>) -> Result<Option<Found>> {
        let name = file.path(self.edition);
        let (raw, changed, own) = match read(&self.game.join(&name))? {
            Some((raw, at)) => (raw, at, true),
            None => match old.map(|o| read(&o.join(&name))).transpose()?.flatten() {
                Some((raw, at)) => (raw, at, false),
                None => return Ok(None),
            },
        };
        let doc = match file {
            Options => Doc::Options(Options::parse(raw.clone())?),
            Studio | Hud | Performance | Filters | Packs(_) => {
                let props = Props::parse(&raw)?;
                ensure!(props.get("format").is_none_or(|f| f == "1"), "newer settings format");
                match file {
                    // Written before layouts had names: the game converts it at its next start.
                    Hud => ensure!(props.get("format").is_some() && props.get("name.STANDARD").is_some(), "older layouts"),
                    // The game protects a damaged file. Leave it to the player as well.
                    Studio => ensure!(props.len() > 1, "empty settings"),
                    _ => {}
                }
                Doc::Props(props)
            }
            Waypoints => {
                ensure!(formats::waypoints(&raw).is_some(), "damaged waypoints");
                Doc::Raw(raw.clone())
            }
            Servers => {
                ensure!(formats::ServerList::parse(&raw).is_some(), "damaged server list");
                Doc::Raw(raw.clone())
            }
            Blocked | Marked => {
                ensure!(formats::players(&raw, file.players().unwrap_or(0)).is_some(), "damaged player list");
                Doc::Raw(raw.clone())
            }
            Sprint | Visibility | Support | Online | Count | Cape(_) => Doc::Raw(raw.clone()),
        };
        Ok(Some(Found { raw: own.then_some(raw), doc, changed }))
    }
    fn props(&self, file: &File) -> Option<&Props> {
        match self.files.get(file) {
            Some(Found { doc: Doc::Props(p), .. }) => Some(p),
            _ => None,
        }
    }
    fn raw(&self, file: &File) -> Option<&[u8]> {
        match self.files.get(file) {
            Some(Found { doc: Doc::Raw(b), .. }) => Some(b),
            _ => None,
        }
    }
    fn note(&mut self, key: String, value: Option<String>) {
        match value {
            Some(v) if valid(&key, &v) => _ = self.values.insert(key, v),
            Some(_) => _ = self.blocked.insert(key),
            None => {}
        }
    }
    /// Everything shared, in the words of 1.8.9. `clouds` is what "on" means in 1.7.10, which has one kind.
    fn collect(&mut self, clouds: &str) {
        let e = self.edition;
        let t = table();
        let mut found: Vec<(String, Option<String>)> = Vec::new();
        if let Some(Found { doc: Doc::Options(o), .. }) = self.files.get(&Options) {
            for name in vanilla_names() {
                let value = match (e, name.as_str()) {
                    (LEGACY, "renderClouds") => o.get("clouds").map(|v| if v == "true" { clouds.to_owned() } else { v }),
                    (_, "resourcePacks") => o.get(&name).map(|v| pack_list(&v).map_or(v, |n| json_ascii(&n))),
                    _ => o.get(&name),
                };
                if o.twice(if e == LEGACY && name == "renderClouds" { "clouds" } else { &name }) {
                    found.push((format!("o.{name}"), Some(DAMAGED.into())));
                } else {
                    found.push((format!("o.{name}"), value));
                }
            }
        }
        if let Some(p) = self.props(&Studio) {
            let get = |k: &str| p.get(k).map(str::to_owned);
            for name in SINGLES.into_iter().chain(t.switches.keys().map(String::as_str)) {
                found.push((format!("s.{name}"), get(name)));
            }
            for name in t.keys.keys() {
                found.push((format!("s.keys.{name}"), get(&format!("keys.{name}"))));
            }
            // Before the twelve rows, 1.7.10 had four groups. The game converts them at its next start.
            let old_rows = e == LEGACY && p.get("VANILLA_ROWS.0").is_none() && p.keys().any(|k| k.starts_with("VANILLA_HUD."));
            for (name, (other, _)) in &t.fields {
                if old_rows && name.starts_with("VANILLA_HUD.") {
                    found.push((format!("s.{name}"), Some(DAMAGED.into())));
                } else {
                    found.push((format!("s.{name}"), get(if e == MODERN { name } else { other })));
                }
            }
            if e == LEGACY {
                found.push(("p.insetSmoothLighting".into(), get("ENHANCED_AO")));
            }
            for layout in 0..LAYOUTS.len() {
                for (widget, w) in &t.widgets {
                    let at = format!("hud.{layout}.{}.", w.place[e]);
                    let field = |f: &str| get(&format!("{at}{f}"));
                    let place = match (field("x"), field("y")) {
                        (None, None) => first_place(widget),
                        (x, y) => format!("{},{}", x.unwrap_or("8".into()), y.unwrap_or_else(|| (8 + 12 * w.place[e]).to_string())),
                    };
                    found.push((format!("s.hud.{layout}.{widget}.pos"), Some(place)));
                    let extra: &[&str] = match widget.as_str() {
                        "CPS" => &["divider", "hideSeconds", "caption"],
                        w if w.starts_with("CUSTOM_TEXT") => &["caption"],
                        _ => &[],
                    };
                    for f in ["scale", "color", "bg", "shadow", "format"].iter().chain(extra) {
                        found.push((format!("s.hud.{layout}.{widget}.{f}"), field(f)));
                    }
                }
                for name in t.options.keys() {
                    if let Some((widget, option)) = name.split_once('.') {
                        let value = get(&format!("hud.{layout}.{}.{option}", t.widgets[widget].place[e]));
                        found.push((format!("s.hud.{layout}.{widget}.{option}"), value));
                    }
                }
            }
        }
        if let Some(p) = self.props(&Hud) {
            let get = |k: &str| p.get(k).map(str::to_owned);
            found.push(("h.active".into(), get("active")));
            for layout in LAYOUTS {
                found.push((format!("h.name.{layout}"), get(&format!("name.{layout}"))));
                for widget in t.widgets.keys() {
                    let mut value = get(&format!("{layout}.{widget}"));
                    if e == LEGACY && value.is_none() && widget == "FREE_SLOTS" {
                        value = get(&format!("{layout}.INVENTORY_SPACE")); // its name up to 0.1.20
                    }
                    found.push((format!("h.{layout}.{widget}"), value));
                }
            }
        }
        if let Some(p) = self.props(&Performance) {
            for (name, modern) in PERFORMANCE {
                if e == MODERN || name != "insetSmoothLighting" {
                    found.push((format!("p.{name}"), p.get(if e == MODERN { modern } else { name }).map(str::to_owned)));
                }
            }
        }
        if let Some(p) = self.props(&Filters) {
            for key in p.keys().filter(|k| k.strip_prefix("rule.").is_some_and(|n| within(n, 0, 99))) {
                found.push((format!("c.{key}"), p.get(key).map(formats::current_rule)));
            }
        }
        for slot in 1..=4 {
            if let Some(p) = self.props(&Packs(slot)) {
                let names: Option<Vec<String>> = p.get("count").and_then(|c| c.parse::<usize>().ok()).filter(|c| *c <= 512)
                    .and_then(|c| (0..c).map(|i| p.get(&format!("pack.{i}")).map(str::to_owned)).collect());
                found.push((format!("k.{slot}"), Some(names.map_or(String::new(), |n| json_ascii(&n)))));
            }
        }
        for (file, found_file) in &self.files {
            let Doc::Raw(bytes) = &found_file.doc else { continue };
            let word = || Some(String::from_utf8_lossy(bytes).trim_end_matches(['\n', '\r']).to_owned());
            match file {
                Sprint => found.push(("t.sprint".into(), word())),
                Visibility => found.push(("t.visibility".into(), word())),
                Support => found.push(("t.support".into(), word())),
                Online => found.push(("t.online".into(), word())),
                Count => found.push(("t.count".into(), word())),
                Cape(id) => found.push((format!("t.cape.{id}"), word())),
                Waypoints => found.push(("x.waypoints".into(), Some(hash(bytes)))),
                Servers => found.push(("x.servers".into(), Some(hash(bytes)))),
                Blocked => found.push(("x.blocked".into(), Some(hash(bytes)))),
                Marked => found.push(("x.marked".into(), Some(hash(bytes)))),
                _ => {}
            }
        }
        for (key, value) in found {
            self.note(key, value);
        }
    }
    /// Never set, or still as in a new game.
    fn untouched(&self, key: &str) -> bool {
        match self.values.get(key) {
            None => true,
            Some(v) if key.starts_with("x.") => match self.raw(&home(self.edition, key)) {
                Some(raw) if key == "x.servers" => formats::ServerList::parse(raw).is_none_or(|l| l.is_empty()),
                Some(raw) => raw.iter().all(u8::is_ascii_whitespace),
                None => v.is_empty(),
            },
            Some(v) => initial(self.edition, key).as_ref() == Some(v),
        }
    }

    // ---- Writing ----

    fn props_mut(&mut self, file: File) -> &mut Props {
        let found = self.files.entry(file.clone()).or_insert_with(|| {
            let mut fresh = Props::default();
            if file == Hud {
                fresh.set("format", "1");
            }
            Found { raw: None, doc: Doc::Props(fresh), changed: SystemTime::UNIX_EPOCH }
        });
        if !matches!(found.doc, Doc::Props(_)) {
            found.doc = Doc::Props(Props::default());
        }
        match &mut found.doc {
            Doc::Props(p) => p,
            _ => unreachable!(),
        }
    }
    fn set_raw(&mut self, file: File, bytes: Vec<u8>) {
        match self.files.get_mut(&file) {
            Some(found) => found.doc = Doc::Raw(bytes),
            None => _ = self.files.insert(file, Found { raw: None, doc: Doc::Raw(bytes), changed: SystemTime::UNIX_EPOCH }),
        }
    }
    fn put(&mut self, key: &str, value: Option<&str>) {
        let e = self.edition;
        let t = table();
        if let Some((layout, widget, field)) = hud_key(key) {
            let at = format!("hud.{layout}.{}.", t.widgets[widget].place[e]);
            let props = self.props_mut(Studio);
            match (field, value) {
                ("pos", Some(v)) if e == LEGACY && v == first_place(widget) => {
                    props.remove(&format!("{at}x"));
                    props.remove(&format!("{at}y"));
                }
                ("pos", Some(v)) => {
                    let (x, y) = v.split_once(',').unwrap_or(("8", "8"));
                    props.set(&format!("{at}x"), x);
                    props.set(&format!("{at}y"), y);
                }
                (_, Some(v)) => props.set(&format!("{at}{field}"), v),
                (_, None) => props.remove(&format!("{at}{field}")),
            }
            return;
        }
        let (kind, name) = key.split_once('.').unwrap_or((key, ""));
        let mut store = |file: File, name: &str| {
            let props = self.props_mut(file);
            match value {
                Some(v) => props.set(name, v),
                None => props.remove(name),
            }
        };
        match kind {
            "s" => match t.fields.get(name) {
                Some((other, _)) if e == LEGACY => store(Studio, other),
                _ => store(Studio, name),
            },
            "h" => {
                store(Hud, name);
                if e == LEGACY && let Some(layout) = name.strip_suffix(".FREE_SLOTS") {
                    self.props_mut(Hud).remove(&format!("{layout}.INVENTORY_SPACE"));
                }
            }
            "p" if e == LEGACY && name == "insetSmoothLighting" => store(Studio, "ENHANCED_AO"),
            "p" if e == LEGACY => store(Performance, name),
            "p" => store(Performance, PERFORMANCE.iter().find(|(k, _)| *k == name).map_or(name, |(_, m)| m)),
            "c" => store(Filters, name),
            "k" => {
                let Some(names) = value.and_then(pack_list) else { return };
                let mut fresh = Props::default();
                if e == LEGACY {
                    fresh.set("format", "1");
                }
                fresh.set("count", &names.len().to_string());
                for (i, pack) in names.iter().enumerate() {
                    fresh.set(&format!("pack.{i}"), pack);
                }
                *self.props_mut(home(e, key)) = fresh;
            }
            "t" => {
                if let Some(v) = value {
                    self.set_raw(home(e, key), format!("{v}\n").into_bytes());
                }
            }
            "o" => {
                let Some(v) = value else { return };
                let found = self.files.entry(Options).or_insert_with(|| Found { raw: None, doc: Doc::Options(Options::default()), changed: SystemTime::UNIX_EPOCH });
                let Doc::Options(options) = &mut found.doc else { return };
                if e == LEGACY && name == "renderClouds" {
                    options.set("clouds", if v == "false" { "false" } else { "true" });
                } else {
                    if e == MODERN && name == "resourcePacks" {
                        // 1.8.9 drops a pack made for another version unless the player agreed to it once.
                        let list = |o: &Options, k: &str| o.get(k).and_then(|v| pack_list(&v)).unwrap_or_default();
                        let (had, mut agreed) = (list(options, name), list(options, "incompatibleResourcePacks"));
                        let before = agreed.len();
                        for pack in pack_list(v).unwrap_or_default() {
                            if !had.contains(&pack) && !agreed.contains(&pack) {
                                agreed.push(pack);
                            }
                        }
                        if agreed.len() > before {
                            options.set("incompatibleResourcePacks", &json_ascii(&agreed));
                        }
                    }
                    options.set(name, v);
                }
            }
            _ => {}
        }
    }
    fn save(&self, root: &Path, file: &File) -> Result<()> {
        let Some(found) = self.files.get(file) else { return Ok(()) };
        let bytes = match &found.doc {
            Doc::Options(o) => o.bytes().to_vec(),
            Doc::Props(p) => p.bytes(),
            Doc::Raw(b) => b.clone(),
        };
        ensure!(bytes.len() <= file.limit(), "settings too large for the game");
        let name = file.path(self.edition);
        let path = self.game.join(&name);
        let dir = path.parent().context("settings folder")?;
        std::fs::create_dir_all(dir)?;
        #[cfg(windows)]
        let _held = custody::hold_chain(dir)?;
        if let Some(raw) = &found.raw {
            if *raw == bytes {
                return Ok(());
            }
            // The player's file from before the first change, kept once.
            let kept = root.join(BACKUPS).join(["1.8.9", "1.7.10"][self.edition]);
            std::fs::create_dir_all(&kept)?;
            #[cfg(windows)]
            let _held = custody::hold_chain(&kept)?;
            let copy = kept.join(name.replace('/', "_"));
            if read(&copy)?.is_none() {
                replace(&copy, None, raw)?;
            }
        }
        replace(&path, found.raw.as_deref(), &bytes)
    }
}

// ---- The comparison ----------------------------------------------------------------------------

/// What the version that did not start last time was seen with. A value that differs from it was changed.
#[derive(Default, Clone, PartialEq, serde::Serialize, serde::Deserialize)]
#[serde(deny_unknown_fields)]
struct Ledger {
    version: u32,
    /// Files that were compared at least once.
    met: BTreeSet<String>,
    values: Values,
}

struct Plan {
    changes: BTreeMap<String, Option<String>>,
    /// Two different lists at the first meeting: keep the entries of both.
    join: BTreeSet<String>,
    ledger: Ledger,
}

fn plan(mine: &Side, theirs: &Side, prior: &Ledger) -> Plan {
    let mut plan = Plan { changes: BTreeMap::new(), join: BTreeSet::new(), ledger: prior.clone() };
    plan.ledger.version = 2;
    let (modern, legacy) = if mine.edition == MODERN { (mine, theirs) } else { (theirs, mine) };
    let keys: BTreeSet<&String> = mine.values.keys().chain(theirs.values.keys()).collect();
    // First meeting: the one the player set up. 1.8.9 when both were.
    let untouched_hud = |side: &Side| keys.iter().filter(|k| hud(k)).all(|k| side.untouched(k));
    let modern_hud = !untouched_hud(modern) || untouched_hud(legacy);
    let hud_met = prior.met.contains("layouts");
    for key in keys {
        let (my_home, their_home) = (home(mine.edition, key), home(theirs.edition, key));
        if mine.broken.contains(&my_home) || theirs.broken.contains(&their_home)
            || mine.blocked.contains(key) || theirs.blocked.contains(key)
        {
            continue;
        }
        let Some(their_file) = theirs.files.get(&their_home) else { continue };
        let (here, there) = (mine.values.get(key), theirs.values.get(key));
        let take = |plan: &mut Plan, take: bool| {
            // Only a real removal is passed on. A setting the other file never mentions says nothing.
            if there.is_none() && !removable(key) {
                return;
            }
            if take && here != there {
                plan.changes.insert(key.clone(), there.cloned());
            }
            match there {
                Some(v) => _ = plan.ledger.values.insert(key.clone(), v.clone()),
                None => _ = plan.ledger.values.remove(key),
            }
        };
        let Some(my_file) = mine.files.get(&my_home) else {
            take(&mut plan, true); // a new or deleted file
            continue;
        };
        let base = prior.values.get(key);
        let met = prior.met.contains(&my_home.label()) && (!hud(key) || hud_met);
        if here == there {
            take(&mut plan, false);
        } else if !met && hud(key) {
            take(&mut plan, modern_hud == (theirs.edition == MODERN));
        } else if !met || (base.is_none() && here.is_some() && there.is_some()) {
            if key.starts_with("x.") && !mine.untouched(key) && !theirs.untouched(key) {
                plan.join.insert(key.clone());
                take(&mut plan, false);
                continue;
            }
            let theirs_first = if theirs.edition == MODERN { !modern.untouched(key) || legacy.untouched(key) }
                else { modern.untouched(key) && !legacy.untouched(key) };
            take(&mut plan, here.is_none() || (there.is_some() && theirs_first));
        } else {
            let (i_changed, they_changed) = (here != base, there != base);
            let newer = their_file.changed > my_file.changed;
            take(&mut plan, here.is_none() && !removable(key) || they_changed && (!i_changed || newer));
        }
    }
    for file in mine.files.keys().chain(theirs.files.keys()) {
        if theirs.files.contains_key(file) && !theirs.broken.contains(file) && !mine.broken.contains(file) {
            plan.ledger.met.insert(file.label());
            if *file == Studio {
                plan.ledger.met.insert("layouts".into());
            }
        }
    }
    plan
}

fn joined(key: &str, modern: &[u8], legacy: &[u8]) -> Option<Vec<u8>> {
    if key == "x.servers" {
        formats::ServerList::parse(modern)?.with(&formats::ServerList::parse(legacy)?)
    } else if let Some(most) = home(MODERN, key).players() {
        let mut lines = formats::players(modern, most)?;
        for line in formats::players(legacy, most)? {
            let player = line.split(' ').next();
            if !lines.iter().any(|l| l.split(' ').next() == player) {
                lines.push(line);
            }
        }
        (lines.len() <= most).then(|| lines.iter().flat_map(|l| format!("{l}\n").into_bytes()).collect())
    } else {
        let mut lines = formats::waypoints(modern)?;
        for line in formats::waypoints(legacy)? {
            if !lines.contains(&line) {
                lines.push(line);
            }
        }
        let bytes = lines.iter().flat_map(|l| format!("{l}\n").into_bytes()).collect::<Vec<u8>>();
        (lines.len() <= formats::WAYPOINTS && bytes.len() <= Waypoints.limit()).then_some(bytes)
    }
}

// ---- Resource packs: the chosen ones must exist in the other folder too -------------------------

fn pack_folder(side: &Side, root: &Path) -> PathBuf {
    let separate = side.edition == MODERN
        && crate::window::separate_packs(&root.join(GAMES[MODERN])).unwrap_or_else(|| {
            side.props(&Studio).and_then(|p| p.get("PACKS")) == Some("true")
        });
    side.game.join(if separate { "gore-resourcepacks" } else { "resourcepacks" })
}
/// A second name for the same file on disk, so it takes no extra room. False: leave the choice alone.
fn bring_packs(names: &[String], from: &Path, to: &Path) -> Result<bool> {
    let missing: Vec<&String> = names.iter().filter(|n| std::fs::symlink_metadata(to.join(n)).is_err()).collect();
    if missing.is_empty() {
        return Ok(true);
    }
    for name in &missing {
        let plain = std::fs::symlink_metadata(from.join(name)).is_ok_and(|m| m.is_file());
        if !plain || !name.to_ascii_lowercase().ends_with(".zip") {
            return Ok(false);
        }
    }
    std::fs::create_dir_all(to)?;
    #[cfg(windows)]
    let _held = (custody::hold_chain(from)?, custody::hold_chain(to)?);
    for name in missing {
        std::fs::hard_link(from.join(name), to.join(name))?;
    }
    Ok(true)
}

// ---- One pass ----------------------------------------------------------------------------------

fn reconcile(root: &Path, game: &Path, edition: usize) -> Result<usize> {
    ensure!(game == root.join(GAMES[edition]), "unmanaged game folder");
    #[cfg(windows)]
    let _target_holds = custody::hold_chain(game)?;
    let ledger_path = root.join(STATE);
    let ledger_raw = read(&ledger_path)?.map(|(b, _)| b);
    let prior: Ledger = ledger_raw.as_deref().map(serde_json::from_slice).transpose()?.unwrap_or_default();
    ensure!(ledger_raw.is_none() || prior.version == 2, "unknown ledger");
    let old = root.join(OLD_LEGACY);
    let old = (ledger_raw.is_none() && old.is_dir()).then_some(old.as_path());
    let peer = root.join(GAMES[1 - edition]);
    if !peer.is_dir() && old.is_none() {
        return Ok(0);
    }
    let old_for = |e: usize| old.filter(|_| e == LEGACY);
    #[cfg(windows)]
    let _peer_holds = {
        let mut holds = Vec::new();
        for path in [Some(peer.as_path()).filter(|p| p.is_dir()), old].into_iter().flatten() {
            holds.push(custody::hold_chain(path)?);
        }
        holds
    };
    let mut ids: BTreeSet<String> = capes(game, edition).into_iter().chain(capes(&peer, 1 - edition)).collect();
    if let Some(old) = old {
        ids.extend(capes(old, LEGACY));
    }
    let files = all_files(&ids);
    let mut mine = Side::open(edition, game.to_owned(), old_for(edition), &files);
    let mut theirs = Side::open(1 - edition, peer, old_for(1 - edition), &files);
    // 1.7.10 knows clouds on or off. Keep the kind that 1.8.9 has, or had when the two last met.
    let known = |v: Option<&String>| v.filter(|v| matches!(v.as_str(), "true" | "fast")).cloned();
    let (modern, legacy) = if edition == MODERN { (&mut mine, &mut theirs) } else { (&mut theirs, &mut mine) };
    modern.collect("true");
    let clouds = known(prior.values.get("o.renderClouds")).or_else(|| known(modern.values.get("o.renderClouds")));
    legacy.collect(clouds.as_deref().unwrap_or("true"));

    let mut plan = plan(&mine, &theirs, &prior);
    // A list of packs is only useful with the packs.
    let (from, to) = (pack_folder(&theirs, root), pack_folder(&mine, root));
    for key in ["o.resourcePacks", "k.1", "k.2", "k.3", "k.4"] {
        let Some(Some(list)) = plan.changes.get(key) else { continue };
        if !pack_list(list).is_some_and(|names| bring_packs(&names, &from, &to).unwrap_or(false)) {
            plan.changes.remove(key);
            match prior.values.get(key) {
                Some(v) => _ = plan.ledger.values.insert(key.into(), v.clone()),
                None => _ = plan.ledger.values.remove(key),
            }
        }
    }
    let mut touched: BTreeSet<File> = BTreeSet::new();
    for (key, value) in &plan.changes {
        let file = home(edition, key);
        if key.starts_with("x.") {
            if let Some(bytes) = theirs.raw(&home(1 - edition, key)) {
                mine.set_raw(file.clone(), bytes.to_vec());
            }
        } else {
            mine.put(key, value.as_deref());
        }
        touched.insert(file);
    }
    for key in &plan.join {
        let file = home(edition, key);
        let (Some(a), Some(b)) = (mine.raw(&file), theirs.raw(&file)) else { continue };
        let (first, second) = if edition == MODERN { (a, b) } else { (b, a) };
        if let Some(both) = joined(key, first, second) {
            mine.set_raw(file.clone(), both);
            touched.insert(file);
        }
    }
    // Settings of the old with-mods folder move in even when nothing else changed.
    touched.extend(mine.files.iter().filter(|(_, f)| f.raw.is_none()).map(|(k, _)| k.clone()));
    let mut lost = BTreeSet::new();
    for file in &touched {
        if mine.save(root, file).is_err() {
            lost.insert(file.clone());
        }
    }
    // Whatever could not be written stays a change for the next start.
    for key in plan.changes.keys().chain(&plan.join).filter(|k| lost.contains(&home(edition, k))) {
        match prior.values.get(key) {
            Some(v) => _ = plan.ledger.values.insert(key.clone(), v.clone()),
            None => _ = plan.ledger.values.remove(key),
        }
    }
    for file in &lost {
        eprintln!("event=shared_settings_unsaved file={}", file.label().split('-').next().unwrap_or(""));
        if !prior.met.contains(&file.label()) {
            plan.ledger.met.remove(&file.label());
        }
    }
    // If interrupted here, the pair that was already written compares equal next time.
    if plan.ledger != prior {
        replace(&ledger_path, ledger_raw.as_deref(), &serde_json::to_vec_pretty(&plan.ledger)?)?;
    }
    Ok(plan.changes.len())
}
/// Never stops a game from starting.
pub(crate) fn before_play(root: &Path, game: &Path, edition: Edition) {
    match reconcile(root, game, edition as usize) {
        Ok(0) => {}
        Ok(n) => eprintln!("event=shared_settings count={n}"),
        Err(_) => eprintln!("event=shared_settings_skipped"),
    }
}

