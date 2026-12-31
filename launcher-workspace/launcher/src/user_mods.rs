//! Local Fabric mods with separate 1.8.9 and 1.7.10 catalogs.
use crate::{
    Action, PlayProfile,
    minecraft::{Mode, VERSION},
};
use anyhow::{Context, Result, ensure};
use serde::Deserialize;
use sha2::{Digest, Sha256};
use std::{
    collections::HashSet,
    fs::{self, File},
    io::{self, BufReader, Read, Seek, SeekFrom},
    path::{Path, PathBuf},
};
use tempfile::{NamedTempFile, TempDir};

#[path = "managed_bridge.rs"]
mod managed_bridge;

const MAX_JARS: usize = 64;
const MAX_JAR: u64 = 64 * 1024 * 1024;
const MAX_TOTAL: u64 = 256 * 1024 * 1024;
const MAX_UNZIPPED: u64 = 512 * 1024 * 1024;
const MAX_ENTRY: u64 = 128 * 1024 * 1024;
const MAX_METADATA: u64 = 128 * 1024;
const LOADER: Version = [0, 19, 5];
const GAME_189: Version = [1, 8, 9];
const GAME_1710: Version = [1, 7, 10];
const JAVA: Version = [25, 0, 5];

/// Declarative compatibility catalog. Selecting a catalog does not enable
/// a runtime, rewrite the loader profile, or authorize launch.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub(crate) enum GameLine {
    Ornithe189,
    Ornithe1710,
}

impl GameLine {
    pub(crate) const fn version(self) -> &'static str {
        match self {
            Self::Ornithe189 => VERSION,
            Self::Ornithe1710 => "1.7.10",
        }
    }

    const fn game(self) -> Version {
        match self {
            Self::Ornithe189 => GAME_189,
            Self::Ornithe1710 => GAME_1710,
        }
    }
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Choice {
    Clean,
    TrustedOnce,
}

pub fn select(
    action: &Action,
    mode: Mode,
    client: Option<&Path>,
    bundled: &Path,
) -> Result<Option<Choice>> {
    let Action::Play { launch, profile, trust_custom_mods, .. } = action else {
        return Ok(None);
    };
    let ordinary = mode == Mode::Play
        && matches!(profile, PlayProfile::MaxFps | PlayProfile::Standard)
        && client.is_some()
        && launch.capture_frames.is_none()
        && launch.experiments.is_empty();
    if !*trust_custom_mods {
        return Ok(ordinary.then_some(Choice::Clean));
    }
    ensure!(ordinary && *profile == PlayProfile::MaxFps, "custom mods require ordinary licensed Gore Client Play");
    ensure!(
        client == Some(dunce::canonicalize(bundled)?.as_path()),
        "custom mods require the bundled Gore Client"
    );
    Ok(Some(Choice::TrustedOnce))
}

fn plain(meta: &fs::Metadata) -> Result<()> {
    ensure!(!meta.is_symlink(), "custom mod links are not supported");
    #[cfg(windows)]
    {
        use std::os::windows::fs::MetadataExt;
        ensure!(meta.file_attributes() & 0x400 == 0, "custom mod reparse points are not supported");
    }
    Ok(())
}

#[cfg(windows)]
fn disk_path(path: &Path) -> Result<()> {
    use std::{os::windows::ffi::OsStrExt, path::{Component, Prefix}};
    use windows_sys::Win32::{
        Storage::FileSystem::GetDriveTypeW, System::WindowsProgramming::DRIVE_FIXED,
    };
    let mut parts = path.components();
    ensure!(
        matches!(parts.next(), Some(Component::Prefix(p)) if matches!(p.kind(), Prefix::Disk(_)))
            && matches!(parts.next(), Some(Component::RootDir))
            && parts.all(|part| matches!(part, Component::Normal(value) if !value.encode_wide().any(|unit| unit == 0))),
        "choose a file or directory on a local drive, not a link or network share"
    );
    let drive = path.ancestors().last().context("missing local drive")?;
    let root: Vec<_> = drive.as_os_str().encode_wide().chain(Some(0)).collect();
    ensure!(unsafe { GetDriveTypeW(root.as_ptr()) } == DRIVE_FIXED, "custom mods require a fixed local drive");
    Ok(())
}

#[cfg(windows)]
fn hold_windows_directory(path: &Path) -> Result<File> {
    use std::os::windows::fs::OpenOptionsExt;
    use windows_sys::Win32::Storage::FileSystem::{
        FILE_FLAG_BACKUP_SEMANTICS, FILE_FLAG_OPEN_REPARSE_POINT, FILE_SHARE_READ, FILE_SHARE_WRITE,
    };
    let dir = File::options().read(true).share_mode(FILE_SHARE_READ | FILE_SHARE_WRITE)
        .custom_flags(FILE_FLAG_BACKUP_SEMANTICS | FILE_FLAG_OPEN_REPARSE_POINT).open(path)?;
    let meta = dir.metadata()?;
    plain(&meta)?;
    ensure!(meta.is_dir(), "expected an ordinary local directory");
    Ok(dir)
}

fn hold_chain(path: &Path) -> Result<Vec<File>> {
    #[cfg(windows)]
    {
        disk_path(path)?;
        let ancestors: Vec<_> = path.ancestors().collect();
        ancestors.into_iter().rev().map(hold_windows_directory).collect()
    }
    #[cfg(not(windows))]
    {
        ensure!(path.is_absolute(), "custom mod directory must be absolute");
        for ancestor in path.ancestors() {
            let meta = fs::symlink_metadata(ancestor)?;
            plain(&meta)?;
            ensure!(meta.is_dir(), "expected an ordinary local directory");
        }
        Ok(Vec::new())
    }
}

#[cfg(all(windows, feature = "gore-friends-managed", not(test)))]
fn expected_managed_data(data: &Path) -> Result<PathBuf> { Ok(managed_profile(&local_folder()?, data)) }

#[cfg(windows)]
pub(crate) fn local_folder() -> Result<PathBuf> {
    use std::{
        ffi::{OsString, c_void},
        os::windows::ffi::OsStringExt,
        ptr::null_mut,
    };
    use windows_sys::Win32::{
        System::Com::CoTaskMemFree,
        UI::Shell::{FOLDERID_LocalAppData, SHGetKnownFolderPath},
    };
    struct ShellPath(*mut u16);
    impl Drop for ShellPath {
        fn drop(&mut self) { unsafe { CoTaskMemFree(self.0.cast::<c_void>()) } }
    }
    let mut path = ShellPath(null_mut());
    let status = unsafe { SHGetKnownFolderPath(&FOLDERID_LocalAppData, 0, null_mut(), &mut path.0) };
    ensure!(status >= 0 && !path.0.is_null(), "Windows did not provide the launcher data folder");
    let count = (0..32767).find(|&i| unsafe { *path.0.add(i) == 0 }).context("invalid Windows data path")?;
    let local = PathBuf::from(OsString::from_wide(unsafe { std::slice::from_raw_parts(path.0, count) }));
    Ok(local)
}

pub(crate) fn managed_profile(local: &Path, data: &Path) -> PathBuf {
    let preview = local.join("GoreClient-Preview");
    if data == preview { preview } else if crate::home::is_home(data) { data.to_owned() } else { local.join("GoreClient-Friends") }
}

fn data_folder(data: &Path) -> Result<(PathBuf, Vec<File>)> {
    let abs = if data.is_absolute() { data.to_path_buf() } else { std::env::current_dir()?.join(data) };
    #[cfg(all(windows, feature = "gore-friends-managed", not(test)))]
    {
        let expected = expected_managed_data(&abs)?;
        if !abs.exists() {
            ensure!(abs == expected, "custom mods are only available in the managed player data folder");
            let _parent = hold_chain(expected.parent().context("missing data-folder parent")?)?;
            match fs::create_dir(&abs) {
                Ok(()) => {}
                Err(e) if e.kind() == io::ErrorKind::AlreadyExists => {}
                Err(e) => return Err(e.into()),
            }
        }
        // Compare the supplied path with the actual known-folder path; a signed
        // release/cache subdirectory is never the player-mod root.
        let _expected_hold = hold_chain(&expected)?;
        ensure!(dunce::canonicalize(&abs)? == dunce::canonicalize(&expected)?,
            "custom mods are only available in the managed player data folder");
    }
    #[cfg(not(all(windows, feature = "gore-friends-managed", not(test))))]
    if !abs.exists() {
        let _parent = hold_chain(abs.parent().context("missing data-folder parent")?)?;
        match fs::create_dir(&abs) {
            Ok(()) => {}
            Err(e) if e.kind() == io::ErrorKind::AlreadyExists => {}
            Err(e) => return Err(e.into()),
        }
    }
    let holds = hold_chain(&abs)?;
    let canonical = dunce::canonicalize(&abs)?;
    // Only the supervised managed lane has a signed install to protect here.
    // Local developer bundles may legitimately keep their existing .gore
    // directory beside the executable; their clean launch must keep working.
    #[cfg(all(windows, feature = "gore-friends-managed", not(test)))]
    {
        let executable = dunce::canonicalize(std::env::current_exe()?)?;
        ensure!(!canonical.starts_with(executable.parent().context("missing launcher directory")?),
            "custom mods must be outside the signed launcher files");
    }
    Ok((canonical, holds))
}

struct PlayerFolder {
    path: PathBuf,
    _holds: Vec<File>,
}

impl PlayerFolder {
    fn open(data: &Path, line: GameLine) -> Result<Self> {
        let (mut path, mut holds) = data_folder(data)?;
        for part in ["player-mods", line.version()] {
            path.push(part);
            match fs::create_dir(&path) {
                Ok(()) => {}
                Err(e) if e.kind() == io::ErrorKind::AlreadyExists => {}
                Err(e) => return Err(e.into()),
            }
            #[cfg(windows)]
            holds.push(hold_windows_directory(&path)?);
            let meta = fs::symlink_metadata(&path)?;
            plain(&meta)?;
            ensure!(meta.is_dir() && dunce::canonicalize(&path)? == path,
                "invalid versioned player mods directory");
        }
        Ok(Self { path, _holds: holds })
    }
}

pub fn directory(data: &Path) -> Result<PathBuf> {
    directory_for(data, GameLine::Ornithe189)
}

/// Local storage only.
pub(crate) fn directory_for(data: &Path, line: GameLine) -> Result<PathBuf> {
    Ok(PlayerFolder::open(data, line)?.path)
}

// Reserve actual bundled IDs and their versioned nested families even if a feature is off.
const RESERVED: &[&str] = &[
    "minecraft", "java", "fabricloader", "mixinextras", "gore_client", "wiped_client", "pylon",
    "celeritas", "sarcio", "asynclogger", "dynamic_fps", "osl", "starlight",
    "windows-priority-boost", "gore_pylon_abi", "com_github_llamalad7_mixinextras", "net_lostluma_battery",
    "net_java_dev_jna_jna", "net_java_dev_jna_jna-platform",
];

fn reserved(id: &str, line: GameLine) -> bool {
    RESERVED.contains(&id) || id.starts_with("osl-") || id.starts_with("io_netty_netty-")
        || (line == GameLine::Ornithe1710
            && matches!(id, "gore_client_1710" | "gore_client" | "forge" | "neoforge" | "quilt_loader"))
}

#[derive(Deserialize, Default)]
struct Constraints {
    minecraft: Option<serde_json::Value>,
    fabricloader: Option<serde_json::Value>,
    java: Option<serde_json::Value>,
    forge: Option<serde_json::Value>,
    neoforge: Option<serde_json::Value>,
    quilt_loader: Option<serde_json::Value>,
    #[serde(flatten)]
    other: std::collections::BTreeMap<String, serde_json::Value>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct Metadata {
    schema_version: u32,
    id: String,
    version: String,
    #[serde(default)] environment: Option<String>,
    #[serde(default)] provides: Vec<String>,
    #[serde(default)] jars: Vec<serde_json::Value>,
    #[serde(default)] depends: Constraints,
    #[serde(default)] breaks: Constraints,
}

type Version = [u32; 3];

fn version_parts(text: &str) -> Option<(Version, usize, bool)> {
    let mut values = [0; 3];
    let mut width = 0;
    let mut wild = false;
    for part in text.split('.') {
        if wild || width >= 3 || part.is_empty() { return None; }
        if matches!(part, "*" | "x" | "X") {
            wild = true;
            continue;
        }
        if part.len() > 9 || !part.bytes().all(|b| b.is_ascii_digit()) { return None; }
        values[width] = part.parse().ok()?;
        width += 1;
    }
    Some((values, width, wild))
}

fn predicate_term(term: &str, target: Version) -> Option<(bool, bool)> {
    let op = [">=", "<=", ">", "<", "~", "^", "="].into_iter()
        .find(|&op| term.starts_with(op)).unwrap_or("");
    let (known, width, wild) = version_parts(term.strip_prefix(op)?)?;
    if wild {
        if !matches!(op, "" | "=") { return None; }
        return Some((target[..width] == known[..width], width > 0));
    }
    if width == 0 { return None; }
    let matches = match op {
        "" | "=" => target == known,
        ">=" => target >= known,
        "<=" => target <= known,
        ">" => target > known,
        "<" => target < known,
        "~" => target >= known && target[..2] == known[..2],
        "^" => target >= known && target[0] == known[0],
        _ => return None,
    };
    Some((matches, true))
}

/// A conservative subset of Fabric version predicates. An unknown expression
/// is refused, never treated as "compatible". Fabric still owns final dependency resolution.
fn predicate(v: &serde_json::Value, target: Version, explicit: bool) -> Option<bool> {
    let one = |s: &str| {
        if s.is_empty() || s.len() > 160 { return None; }
        let mut matches = true;
        let mut specified = false;
        let mut terms = 0;
        for term in s.split_ascii_whitespace() {
            terms += 1;
            if terms > 8 { return None; }
            let (ok, bound) = predicate_term(term, target)?;
            matches &= ok;
            specified |= bound;
        }
        if terms == 0 { None } else { Some(matches && (specified || !explicit)) }
    };
    match v {
        serde_json::Value::String(s) => one(s),
        serde_json::Value::Array(values) if !values.is_empty() && values.len() <= 16 => {
            let mut any = false;
            for v in values { any |= one(v.as_str()?)?; }
            Some(any)
        }
        _ => None,
    }
}

fn check_constraints(depends: &Constraints, breaks: &Constraints, line: GameLine) -> Result<()> {
    let ver = line.version();
    ensure!(depends.forge.is_none() && depends.neoforge.is_none() && depends.quilt_loader.is_none(),
        "this JAR requires a different loader (use Ornithe/Fabric for Minecraft {ver})");
    if line == GameLine::Ornithe1710 {
        // The 1.7.10 setup does not ship OSL or Packs. This check may
        // not imply that these dependencies can be fulfilled by the launcher.
        ensure!(!depends.other.keys().any(|id| id == "osl" || id.starts_with("osl-") || id == OFFICIAL_PACKS.id),
            "this dependency is not part of the guarded 1.7.10 profile");
    }
    let game = line.game();
    ensure!(depends.minecraft.as_ref().and_then(|v| predicate(v, game, true)) == Some(true),
        "the mod must explicitly support Minecraft {ver}");
    for (dep, banned, target, label) in [
        (&depends.minecraft, &breaks.minecraft, game, "the selected Minecraft version"),
        (&depends.fabricloader, &breaks.fabricloader, LOADER, "the bundled Fabric Loader"),
        (&depends.java, &breaks.java, JAVA, "the bundled Java 25 runtime"),
    ] {
        ensure!(dep.as_ref().is_none_or(|v| predicate(v, target, false) == Some(true)),
            "the mod does not support {label}");
        ensure!(banned.as_ref().is_none_or(|v| predicate(v, target, false) == Some(false)),
            "the mod declares a conflict with {label}");
    }
    Ok(())
}

fn id_valid(id: &str) -> bool {
    (2..=64).contains(&id.len()) && id.as_bytes()[0].is_ascii_lowercase()
        && id.bytes().all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'-' || b == b'_')
}

fn archive_name(name: &str) -> bool {
    !name.is_empty() && name.len() <= 1024
        && !name.contains(['\\', ':'])
        && !name.chars().any(char::is_control)
        && name.strip_suffix('/').unwrap_or(name).split('/').all(|part| {
            !part.is_empty() && part != "." && part != ".."
        })
}

#[cfg(test)]
fn inspect<R: Read + Seek>(file: R, seen: &mut HashSet<String>) -> Result<String> {
    inspect_for(file, seen, GameLine::Ornithe189)
}

// Only the specific upstream bridge below may bring its three bundled libraries.
// ForgeCompat reads Forge JARs directly from the same per-launch mods directory.
pub(crate) const FORGE_COMPAT: ImportPin = ImportPin {
    id: "forgecompat",
    bytes: 4_564_830,
    sha256: "81aa3fcd5c292aae0d201ffb52ee5edfed3829006027df05d92b5bd67b6a3dd2",
};

#[derive(Default)]
struct ForgeRequirements(Vec<(String,String,Option<String>)>);

impl ForgeRequirements {
    fn add(&mut self, owner:&str, spec:&str) -> Result<()> {
        let spec=spec.trim();
        let spec=spec.strip_prefix("required-before:").or_else(||spec.strip_prefix("required-after:")).unwrap_or(spec);
        let (name,range)=match spec.split_once('@'){
            Some((id,range))=>(id,Some(range.trim())),
            None=>(spec,None),
        };
        let name=name.trim().to_ascii_lowercase();
        if matches!(name.as_str(),"minecraft"|"forge"|"fml"|"mcp"|"*") {return Ok(())}
        ensure!(forge_name(&name),"Invalid required mod in {owner}");
        ensure!(range.is_none_or(|r|!r.is_empty()&&r.len()<128&&r.bytes().all(|b|!b.is_ascii_control())),
            "Invalid version declaration for dependency {name} of {owner}");
        ensure!(self.0.len()<2048,"Too many Forge requirements");
        self.0.push((owner.to_owned(),name,range.map(str::to_owned)));
        Ok(())
    }
    fn check(&self,seen:&HashSet<String>)->Result<()>{
        let mut reported=HashSet::new();
        let mut details=Vec::new();
        let mut unlisted=0;
        for (owner,needed,range) in &self.0 {
            if seen.contains(&format!("legacyforge-{needed}"))||!reported.insert((owner,needed,range)){continue}
            if details.len()==5{unlisted+=1;continue}
            let version=range.as_ref().map(|r|format!(" (declared {r})")).unwrap_or_default();
            details.push(format!("{owner} needs {needed}{version}"));
        }
        if !details.is_empty(){
            let more=if unlisted>0{format!("; and {unlisted} more")}else{String::new()};
            anyhow::bail!("{}{more}. Add the matching Forge 1.8.9 JARs in Mods or choose Normal.",details.join("; "));
        }
        Ok(())
    }
}

fn forge_name(name:&str)->bool{
    (1..=64).contains(&name.len()) && name.as_bytes()[0].is_ascii_alphanumeric()
        && !name.ends_with('.') && !name.contains("..") && !name.starts_with("legacyforge-")
        && name.bytes().all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || matches!(b,b'-'|b'_'|b'.'))
}

fn forge_id<R: Read + Seek>(zip: &mut zip::ZipArchive<R>, seen: &mut HashSet<String>, line: GameLine,
                            needs:&mut ForgeRequirements) -> Result<String> {
    ensure!(line == GameLine::Ornithe189, "ForgeCompat is available only on 1.8.9");
    let entry=zip.by_name("mcmod.info").context("Choose an Ornithe JAR or a 1.8.9 Forge mod with mcmod.info")?;
    ensure!(entry.is_file() && entry.size()<=MAX_METADATA,"Invalid Forge metadata");
    let mut bytes=Vec::new();
    entry.take(MAX_METADATA+1).read_to_end(&mut bytes)?;
    ensure!(bytes.len() as u64<=MAX_METADATA,"Invalid Forge metadata");
    let raw=bytes.strip_prefix(&[0xef,0xbb,0xbf]).unwrap_or(&bytes);
    let metadata:serde_json::Value=serde_json::from_slice(raw).context("Cannot read mcmod.info")?;
    let list=metadata.as_array().or_else(||metadata.get("modList")?.as_array())
        .context("Expected a Forge mod list")?;
    ensure!((1..=32).contains(&list.len()),"Expected 1 to 32 entries in mcmod.info");
    let mut primary=None;
    for info in list {
        let id=info["modid"].as_str().context("Missing Forge mod ID")?.to_ascii_lowercase();
        ensure!(info["mcversion"].as_str()==Some("1.8.9"),"Each Forge entry must declare Minecraft 1.8.9");
        ensure!(forge_name(&id) && !reserved(&id,line)
                && !matches!(id.as_str(),"forge"|"fml"|"mcp"|"forgecompat"|"packs"|"neoforge"|"gore_client"),
                "Invalid or conflicting Forge mod ID");
        let key=format!("legacyforge-{id}");
        ensure!(seen.insert(id.clone())&&seen.insert(key.clone()),"Duplicate Forge mod {id}");
        primary.get_or_insert(key);
        // Forge can explicitly disable the mcmod.info dependency list in favor
        // of its runtime annotation. Don't turn stale metadata into a hard blocker.
        // Keep the previous fallback for older mods that omit the flag.
        if info["useDependencyInformation"].as_bool()==Some(false){continue}
        if let Some(required)=info["requiredMods"].as_array(){
            for dep in required {
                if let Some(text)=dep.as_str(){needs.add(&id,text)?;}
            }
        }
        // Ordinary before/after declarations influence ordering only.
        let dependencies=&info["dependencies"];
        let specs=dependencies.as_str().into_iter().chain(dependencies.as_array().into_iter()
            .flatten().filter_map(|dep|dep.as_str()));
        for spec in specs.flat_map(|s|s.split(';')).map(str::trim){
            if spec.starts_with("required-after:")||spec.starts_with("required-before:"){
                needs.add(&id,spec)?;
            }
        }
    }
    primary.context("No Forge mod ID")
}

fn inspect_for<R: Read + Seek>(file:R,seen:&mut HashSet<String>,line:GameLine)->Result<String>{
    inspect_with(file,seen,line,&mut ForgeRequirements::default())
}

fn inspect_with<R: Read + Seek>(file:R,seen:&mut HashSet<String>,line:GameLine,
                                needs:&mut ForgeRequirements)->Result<String>{
    let mut zip = zip::ZipArchive::new(file).context("expected a readable mod JAR")?;
    ensure!(zip.len() <= 32_768, "too many entries in the mod archive");
    let mut names = HashSet::new();
    let mut expanded = 0_u64;
    let mut metadata_index = None;
    for n in 0..zip.len() {
        // Raw inventory validation first. Only the one root metadata file is ever decompressed.
        let entry = zip.by_index_raw(n)?;
        let name = entry.name();
        ensure!(entry.name_raw() == name.as_bytes() && archive_name(name) && !entry.is_symlink()
            && names.insert(name.trim_end_matches('/').to_ascii_lowercase()),
            "unsafe or duplicate member in the mod archive");
        expanded = expanded.checked_add(entry.size()).context("mod archive exceeds unpacked bounds")?;
        ensure!(entry.size() <= MAX_ENTRY && expanded <= MAX_UNZIPPED, "mod archive exceeds unpacked bounds");
        if name == "fabric.mod.json" {
            ensure!(entry.is_file() && entry.size() <= MAX_METADATA, "invalid Fabric metadata");
            metadata_index = Some(n);
        }
    }
    let Some(index)=metadata_index else { return forge_id(&mut zip,seen,line,needs); };
    let entry = zip.by_index(index)?;
    let mut bytes = Vec::new();
    entry.take(MAX_METADATA + 1).read_to_end(&mut bytes)?;
    ensure!(!bytes.is_empty() && bytes.len() as u64 <= MAX_METADATA, "invalid Fabric metadata length");
    let meta: Metadata = serde_json::from_slice(&bytes).context("invalid Fabric metadata")?;
    ensure!(meta.schema_version == 1 && (1..=128).contains(&meta.version.trim().len())
        && matches!(meta.environment.as_deref(), None | Some("client" | "*")),
        "expected a client or universal Fabric mod");
    if meta.id == FORGE_COMPAT.id {
        ensure!(line == GameLine::Ornithe189, "ForgeCompat requires 1.8.9");
        let mut stream=zip.into_inner();
        stream.seek(SeekFrom::Start(0))?;
        let mut hash=Sha256::new();
        ensure!(io::copy(&mut stream.take(FORGE_COMPAT.bytes+1),&mut hash)?==FORGE_COMPAT.bytes
            && format!("{:x}",hash.finalize())==FORGE_COMPAT.sha256,
            "Gore manages ForgeCompat. Remove this incompatible bridge JAR from the 1.8.9 mods folder.");
    } else {
        ensure!(meta.jars.is_empty(), "This mod includes bundled libraries that Gore cannot yet load");
    }
    ensure!(meta.provides.len() <= 64, "too many provided mod IDs");
    check_constraints(&meta.depends, &meta.breaks, line)?;
    for id in std::iter::once(&meta.id).chain(&meta.provides) {
        ensure!(id_valid(id) && !id.starts_with("legacyforge-"), "invalid Fabric mod ID");
        ensure!(id != FORGE_COMPAT.id || meta.id == FORGE_COMPAT.id, "Invalid ForgeCompat alias");
        ensure!(id != OFFICIAL_PACKS.id || line == GameLine::Ornithe189,
            "official Packs is only available for Minecraft 1.8.9");
        ensure!(id != OFFICIAL_PACKS.id || meta.id == OFFICIAL_PACKS.id,
            "an unrelated mod cannot claim the official Packs ID");
        ensure!(!reserved(id, line), "this mod claims a reserved mod ID {id}");
        ensure!(seen.insert(id.clone()), "another installed mod already claims the ID {id}");
    }
    Ok(meta.id)
}

fn valid_source_name(name: &str) -> bool {
    name.to_ascii_lowercase().ends_with(".jar") && name.len() <= 255
        && !name.starts_with(['.', '-', '@', ' ']) && !name.contains([':', ';', '/', '\\', '"'])
        && !name.chars().any(char::is_control)
}

fn sources(folder: &Path) -> Result<Vec<PathBuf>> {
    let mut files = Vec::new();
    for entry in fs::read_dir(folder)? {
        let entry = entry?;
        let name = entry.file_name();
        let Some(name) = name.to_str() else { continue; };
        if !name.to_ascii_lowercase().ends_with(".jar") { continue; }
        ensure!(valid_source_name(name), "invalid custom mod filename");
        let meta = fs::symlink_metadata(entry.path())?;
        plain(&meta)?;
        ensure!(meta.is_file(), "custom mods must be regular JAR files");
        ensure!(files.len() < MAX_JARS, "at most 64 custom mods are supported");
        files.push(entry.path());
    }
    files.sort();
    Ok(files)
}

fn opened_jar(source: &Path, remaining: &mut u64) -> Result<(File, u64)> {
    let mut options = File::options();
    options.read(true);
    #[cfg(windows)]
    {
        use std::os::windows::fs::OpenOptionsExt;
        use windows_sys::Win32::Storage::FileSystem::{FILE_FLAG_OPEN_REPARSE_POINT, FILE_SHARE_READ};
        options.custom_flags(FILE_FLAG_OPEN_REPARSE_POINT).share_mode(FILE_SHARE_READ);
    }
    let file = options.open(source).context("could not open the local mod JAR for exclusive inspection")?;
    let meta = file.metadata()?;
    plain(&meta)?;
    #[cfg(windows)]
    {
        use std::os::windows::{fs::MetadataExt, io::AsRawHandle};
        use windows_sys::Win32::Storage::FileSystem::{BY_HANDLE_FILE_INFORMATION, GetFileInformationByHandle};
        let mut raw = BY_HANDLE_FILE_INFORMATION::default();
        ensure!(unsafe { GetFileInformationByHandle(file.as_raw_handle().cast(), &mut raw) } != 0
            && raw.nNumberOfLinks == 1 && meta.file_attributes() & 0x2 == 0,
            "choose a visible ordinary JAR, not a shared link");
    }
    let len = meta.len();
    ensure!(meta.is_file() && len > 0 && len <= MAX_JAR && len <= *remaining,
        "custom mod size limit: 64 MiB each, 256 MiB total");
    *remaining -= len;
    Ok((file, len))
}

fn snapshot_to(source: &Path, dest: &mut File, remaining: &mut u64) -> Result<u64> {
    let (file, len) = opened_jar(source, remaining)?;
    let copied = io::copy(&mut file.take(len + 1), dest)?;
    ensure!(copied == len, "custom mod changed during copy");
    dest.seek(SeekFrom::Start(0))?;
    Ok(len)
}

/// Optional exact companion pin. The same held staged bytes are verified and then committed.
#[derive(Clone, Copy)]
pub(crate) struct ImportPin {
    pub(crate) id: &'static str,
    pub(crate) bytes: u64,
    pub(crate) sha256: &'static str,
}

pub(crate) const OFFICIAL_PACKS: ImportPin = ImportPin {
    id: "packs",
    bytes: 627_461,
    sha256: "74751f13cb5957e215fe14db23643ceca30074f4587d58ef8dc5d7e7653844fd",
};
/// Official 1.1.1 that players may still have from the old optional install. Known, never installed anew.
const EARLIER_PACKS: ImportPin = ImportPin {
    id: "packs",
    bytes: 583_120,
    sha256: "3c2ebe7cb1ee1469d2d31dc6f483e17518bab7fe5d3d3c2be7fd82578edf8fee",
};

fn verify_any_packs(file: &mut File, len: u64, id: &str) -> Result<()> {
    verify_pin(file, len, id, if len == EARLIER_PACKS.bytes { EARLIER_PACKS } else { OFFICIAL_PACKS })
}

fn verify_pin(file: &mut File, actual: u64, id: &str, pin: ImportPin) -> Result<()> {
    file.seek(SeekFrom::Start(0))?;
    let mut hash = Sha256::new();
    ensure!(id == pin.id && actual == pin.bytes
        && io::copy(&mut file.take(actual + 1), &mut hash)? == actual
        && format!("{:x}", hash.finalize()) == pin.sha256,
        "selected JAR does not match the pinned official mod release");
    Ok(())
}

fn import_lock(dir: &Path) -> Result<File> {
    let mut options = File::options();
    options.read(true).write(true).create(true).truncate(false);
    #[cfg(windows)]
    {
        use std::os::windows::fs::OpenOptionsExt;
        use windows_sys::Win32::Storage::FileSystem::FILE_FLAG_OPEN_REPARSE_POINT;
        options.custom_flags(FILE_FLAG_OPEN_REPARSE_POINT).share_mode(0);
    }
    let guard = options.open(dir.join("import.lock")).context("another mod import is in progress")?;
    let meta = guard.metadata()?;
    plain(&meta)?;
    ensure!(meta.is_file(), "invalid local import lock");
    guard.try_lock().context("another mod import is in progress")?;
    Ok(guard)
}

fn import_inner(data: &Path, source: &Path, line: GameLine, pin: Option<ImportPin>) -> Result<String> {
    import_set(data, &[source], line, pin, None)
}

// Hold the import lock across the whole set. A dependency may already be
// present under a different filename, but only reuse byte-identical content.
fn import_set(data: &Path, inputs: &[&Path], line: GameLine, pin: Option<ImportPin>,
              catalog_forge: Option<bool>) -> Result<String> {
    ensure!(!inputs.is_empty() && inputs.len()<=MAX_JARS, "Invalid mod selection");
    ensure!(pin.is_none() || (line==GameLine::Ornithe189 && inputs.len()==1),
        "Pinned mods require Minecraft 1.8.9");
    let mut source_chains=Vec::new();
    for source in inputs {
        ensure!(source.file_name().and_then(|name| name.to_str()).is_some_and(valid_source_name),
                "choose a standalone .jar file");
        source_chains.push(hold_chain(source.parent().context("missing local JAR directory")?)?);
    }
    let store = PlayerFolder::open(data, line)?;
    let _lock = import_lock(&store.path)?;
    let existing = sources(&store.path)?;
    let mut known = HashSet::new();
    let mut seen = HashSet::new();
    let mut remaining = MAX_TOTAL;
    // Keep all existing immutable read handles until the no-overwrite commit.
    let mut read_holds = Vec::with_capacity(existing.len());
    for item in existing {
        let (mut file, len) = opened_jar(&item, &mut remaining)?;
        let id = inspect_for(BufReader::new(&mut file), &mut seen, line)
            .context("check already imported JARs in this game's player mods folder")?;
        if id == OFFICIAL_PACKS.id { verify_any_packs(&mut file, len, &id)?; }
        if inputs.len()>1 {
            file.seek(SeekFrom::Start(0))?;
            let mut hash=Sha256::new();
            io::copy(&mut file,&mut hash)?;
            known.insert(hash.finalize());
        }
        read_holds.push(file);
    }

    let mut staged=Vec::new();
    let mut root=None;
    let mut needs=ForgeRequirements::default();
    for (index, source) in inputs.iter().enumerate() {
        let mut file=NamedTempFile::new_in(&store.path)?;
        let mut limit=MAX_JAR;
        let len=snapshot_to(source,file.as_file_mut(),&mut limit)?;
        if index>0 {
            let mut hash=Sha256::new();
            io::copy(file.as_file_mut(), &mut hash)?;
            file.as_file_mut().seek(SeekFrom::Start(0))?;
            if known.contains(&hash.finalize()) {continue}
        }
        ensure!(read_holds.len()+staged.len()<MAX_JARS,"at most 64 custom mods are supported");
        remaining=remaining.checked_sub(len).context("custom mods exceed the 256 MiB total limit")?;
        let id=inspect_with(BufReader::new(file.as_file_mut()),&mut seen,line,&mut needs)?;
        if let Some(forge)=catalog_forge {
            ensure!(forge==id.starts_with("legacyforge-"),"The JAR metadata does not match the selected loader");
        }
        ensure!(id != FORGE_COMPAT.id, "Forge support is managed automatically. Import the Forge mod itself.");
        if let Some(pin)=pin {verify_pin(file.as_file_mut(),len,&id,pin)?;}
        if id==OFFICIAL_PACKS.id {
            verify_pin(file.as_file_mut(),len,&id,OFFICIAL_PACKS)?;
            ensure!(pin.is_some()||!crate::official_packs::BUILT_IN,
                "Packs is already included. Open it in-game with Right Shift → Mods → Packs.");
        }
        file.as_file().sync_all()?;
        let target=store.path.join(format!("mod-{id}.jar"));
        ensure!(!target.try_exists()?,"A file already exists for {id}. No files changed.");
        if index==0 {root=Some(id);}
        staged.push((file,target));
    }

    // Local imports can be assembled in any order. Catalog sets must be complete.
    if catalog_forge==Some(true){needs.check(&seen)?;}
    // Commit the chosen mod last. Remove only files we just created on a
    // failed commit, never a player's pre-existing JAR.
    let mut created=Vec::new();
    for (file,target) in staged.into_iter().rev() {
        if let Err(err)=file.persist_noclobber(&target) {
            for path in created.iter().rev() {fs::remove_file(path).context("Import interrupted. Check the Installed list.")?;}
            return Err(err).context("Could not save the mod set. Existing files were kept");
        }
        created.push(target);
    }
    root.context("Missing mod")
}

pub(crate) fn import(data: &Path, source: &Path) -> Result<String> {
    import_for(data, source, GameLine::Ornithe189)
}

/// User-selected local file only. This never stages or enables the imported
/// code, invokes an account operation or changes the managed game directory.
pub(crate) fn import_for(data: &Path, source: &Path, line: GameLine) -> Result<String> {
    import_inner(data, source, line, None)
}

pub(crate) fn import_catalog(data: &Path, sources: &[&Path], line: GameLine, forge: bool) -> Result<String> {
    import_set(data, sources, line, None, Some(forge))
}

pub(crate) fn import_with_pin(data: &Path, source: &Path, pin: ImportPin) -> Result<String> {
    import_inner(data, source, GameLine::Ornithe189, Some(pin))
}

/// The player folder is never passed to Fabric. A fresh per-launch scan
/// directory is kept alive until the authenticated game and console have exited.
pub(crate) struct StagedMods {
    // Drop these handles before TempDir cleans up on Windows.
    _holds: Vec<File>,
    _temp: TempDir,
    official_packs: bool,
}

impl StagedMods {
    #[cfg(test)]
    fn path(&self) -> &Path { self._temp.path() }
    pub(crate) fn includes_official_packs(&self) -> bool { self.official_packs }
}

pub fn stage(data: &Path, choice: Option<Choice>, args: &mut Vec<String>) -> Result<Option<StagedMods>> {
    stage_for(data, GameLine::Ornithe189, choice, args)
}
pub(crate) fn stage_with_bundled_packs(
    data: &Path, choice: Option<Choice>, args: &mut Vec<String>,
) -> Result<Option<StagedMods>> {
    stage_inner(data, GameLine::Ornithe189, choice, args, true)
}

/// The 1.7.10 loader takes its inputs from the private game directory. This
/// function handles JVM overrides only, which are restricted to 1.8.9.
pub(crate) fn stage_for(
    data: &Path,
    line: GameLine,
    choice: Option<Choice>,
    args: &mut Vec<String>,
) -> Result<Option<StagedMods>> {
    stage_inner(data,line,choice,args,false)
}

fn stage_inner(
    data: &Path, line: GameLine, choice: Option<Choice>, args: &mut Vec<String>, built_in_packs: bool,
) -> Result<Option<StagedMods>> {
    if line == GameLine::Ornithe1710 {
        ensure!(choice != Some(Choice::TrustedOnce),
            "1.7.10 uses a game-local mod snapshot");
        ensure!(!args.iter().any(|arg| {
            matches!(arg.split('=').next(), Some(
                "-Dfabric.addMods" | "-Dfabric.modsFolder" | "-Dfabric.gameJarPath"
                | "-Dfabric.gameJarPath.client" | "-Dfabric.configDir" | "-Dfabric.gameJarPath.server"
            ))
        }), "the guarded 1.7.10 runtime does not accept external Fabric paths");
        for (property, exact) in [
            ("-Dfabric.gameVersion", "-Dfabric.gameVersion=1.7.10"),
            ("-Dfabric.fixPackageAccess", "-Dfabric.fixPackageAccess=true"),
        ] {
            let mut values = args.iter().filter(|arg| arg.split('=').next() == Some(property));
            ensure!(values.next().is_some_and(|arg| arg == exact) && values.next().is_none(),
                "the 1.7.10 launcher must retain the exact guarded Ornithe profile");
        }
        // Do not open, create, scan or pass any player directory (including 1.8.9).
        return Ok(None);
    }
    let Some(choice) = choice else { return Ok(None); };
    let (data, holds) = data_folder(data)?;
    let temp = tempfile::Builder::new().prefix("play-mods-").tempdir_in(&data)?;
    let mut staged = StagedMods { _holds: holds, _temp: temp, official_packs: false };
    #[cfg(windows)]
    staged._holds.push(hold_windows_directory(staged._temp.path())?);
    if choice == Choice::TrustedOnce {
        let store = PlayerFolder::open(&data, line)?;
        let _snapshot_lock = import_lock(&store.path)?;
        let list = sources(&store.path)?;
        ensure!(!list.is_empty(), "no 1.8.9 mods are imported");
        let mut seen = HashSet::new();
        let mut remaining = MAX_TOTAL;
        let mut needs=ForgeRequirements::default();
        for (n, source) in list.into_iter().enumerate() {
            let target = staged._temp.path().join(format!("player-{n:03}.jar"));
            let mut out = File::create_new(&target)?;
            snapshot_to(&source, &mut out, &mut remaining)?;
            drop(out);
            let mut one = MAX_JAR;
            let (mut held, len) = opened_jar(&target, &mut one)?;
            if built_in_packs && (len == OFFICIAL_PACKS.bytes || len == EARLIER_PACKS.bytes) {
                let exact=verify_any_packs(&mut held,len,OFFICIAL_PACKS.id).is_ok();
                if exact {
                    // The old optional install remains untouched. Skip only its pinned
                    // bytes, wherever stored, and discard only this owned snapshot copy.
                    drop(held);
                    fs::remove_file(&target)?;
                    continue;
                }
                held.seek(SeekFrom::Start(0))?;
            }
            let id = inspect_with(BufReader::new(&mut held), &mut seen, line, &mut needs)
                .with_context(|| format!("check local mod {:?}", source.file_name().unwrap_or_default()))?;
            if id == OFFICIAL_PACKS.id {
                ensure!(!built_in_packs,"A different Packs JAR is installed. Remove that copy or choose Normal; official Packs is built in.");
                verify_any_packs(&mut held, len, &id)?;
                staged.official_packs = true;
            }
            staged._holds.push(held);
        }
        needs.check(&seen)?;
        managed_bridge::stage_if_required(&data, &mut staged, &mut seen)?;
    }
    let path = staged._temp.path().to_str().context("invalid Fabric mods folder")?;
    args.push(format!("-Dfabric.modsFolder={path}"));
    Ok(Some(staged))
}

/// Keep the validated files read-only until the JVM exits, then close the
/// handles before the temporary paths remove their own copies.
pub(crate) struct LegacyMods {
    holds: Vec<File>,
    paths: Vec<tempfile::TempPath>,
}

/// `managed` names Gore's own files in the folder: the client, and with Velox also the renderer and Pylon.
pub(crate) fn stage_legacy(data: &Path, game: &Path, managed: &[&str]) -> Result<LegacyMods> {
    let line = GameLine::Ornithe1710;
    let store = PlayerFolder::open(data, line)?;
    let list = sources(&store.path)?;
    ensure!(!list.is_empty(), "no 1.7.10 mods are imported");
    let mods = game.join("mods");
    let mut staged = LegacyMods { holds: hold_chain(&mods)?, paths: Vec::new() };
    let mut remaining = MAX_TOTAL;
    let mut ids = HashSet::new();
    for source in list {
        let mut out = tempfile::Builder::new().prefix("gore-once-").suffix(".jar").tempfile_in(&mods)?;
        snapshot_to(&source, out.as_file_mut(), &mut remaining)?;
        let path = out.into_temp_path();
        let mut one = MAX_JAR;
        let (mut file, _) = opened_jar(&path, &mut one)?;
        inspect_for(BufReader::new(&mut file), &mut ids, line)?;
        staged.holds.push(file);
        staged.paths.push(path);
    }
    let mut expected: HashSet<PathBuf> = staged.paths.iter().map(|p| p.to_path_buf()).collect();
    expected.extend(managed.iter().map(|name| mods.join(name)));
    for entry in fs::read_dir(&mods)? {
        ensure!(expected.remove(&entry?.path()), "unexpected JAR in the managed 1.7.10 directory");
    }
    ensure!(expected.is_empty(), "1.7.10 mod snapshot incomplete");
    Ok(staged)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::Cli;
    use clap::Parser;
    use std::io::Write;

    fn jar(path: &Path, entries: &[(&str, &[u8])]) {
        let mut out = zip::ZipWriter::new(File::create_new(path).unwrap());
        for (name, bytes) in entries {
            out.start_file(*name, zip::write::SimpleFileOptions::default()
                .compression_method(zip::CompressionMethod::Stored)).unwrap();
            out.write_all(bytes).unwrap();
        }
        out.finish().unwrap();
    }

    const META: &str = r#"{"schemaVersion":1,"id":"fixture","version":"1.0","environment":"client","depends":{"minecraft":"1.8.9","fabricloader":">=0.17.0","java":">=8"}}"#;

    #[test]
    fn forge_set_checks_all_declared_ids_and_required_mods() -> Result<()> {
        let dir = tempfile::tempdir()?;
        let multi = dir.path().join("feature.jar");
        jar(&multi, &[("mcmod.info", br#"{"modList":[
            {"modid":"Feature","mcversion":"1.8.9","dependencies":"after:optional;required-after:Core@[1.0,)"},
            {"modid":"Submod","mcversion":"1.8.9","requiredMods":["Forge","Feature","helper"]}
        ]}"#)]);
        let mut seen = HashSet::new();
        let mut needs = ForgeRequirements::default();
        let line = GameLine::Ornithe189;
        assert_eq!(inspect_with(File::open(&multi)?, &mut seen, line, &mut needs)?, "legacyforge-feature");
        assert!(seen.contains("legacyforge-submod"));
        let missing=needs.check(&seen).unwrap_err().to_string();
        assert!(missing.contains("needs core (declared [1.0,))")&&missing.contains("needs helper"));
        let core = dir.path().join("core.jar");
        jar(&core, &[("mcmod.info", br#"[{"modid":"core","mcversion":"1.8.9"}]"#)]);
        inspect_with(File::open(&core)?, &mut seen, line, &mut needs)?;
        assert!(needs.check(&seen).unwrap_err().to_string().contains("needs helper"));
        let helper = dir.path().join("helper.jar");
        jar(&helper, &[("mcmod.info", br#"[{"modid":"helper","mcversion":"1.8.9"}]"#)]);
        inspect_with(File::open(&helper)?, &mut seen, line, &mut needs)?;
        needs.check(&seen)?;
        let ignores_stale = dir.path().join("uses-annotation.jar");
        jar(&ignores_stale,&[("mcmod.info",br#"[{"modid":"annotationmod","mcversion":"1.8.9","useDependencyInformation":false,"requiredMods":["not-a-real'!"]}]"#)]);
        inspect_with(File::open(&ignores_stale)?, &mut seen, line, &mut needs)?;
        needs.check(&seen)?;
        let duplicate = dir.path().join("duplicate.jar");
        jar(&duplicate, &[("mcmod.info", br#"[{"modid":"SUBMOD","mcversion":"1.8.9"}]"#)]);
        assert!(inspect_for(File::open(&duplicate)?, &mut seen, line).is_err());
        Ok(())
    }

    #[test]
    fn forge_is_opt_in_and_version_scoped() -> Result<()> {
        let d=tempfile::tempdir()?;
        let root=d.path();
        assert_eq!(managed_profile(root,&root.join("GoreClient-Preview")),root.join("GoreClient-Preview"));
        assert_ne!(managed_profile(root,&root.join("other")),root.join("other"));
        let path=root.join("forge-test.jar");
        jar(&path,&[("mcmod.info",br#"[{"modid":"SampleMod","mcversion":"1.8.9"}]"#)]);
        assert_eq!(inspect_for(File::open(&path)?,&mut HashSet::new(),GameLine::Ornithe189)?,"legacyforge-samplemod");
        assert!(inspect_for(File::open(&path)?,&mut HashSet::new(),GameLine::Ornithe1710).is_err());
        assert_eq!(import_for(root,&path,GameLine::Ornithe189)?, "legacyforge-samplemod");
        assert!(import_for(root,&path,GameLine::Ornithe1710).is_err());
        let path=root.join("forge-legacy.jar");
        jar(&path,&[("mcmod.info",br#"[{"modid":"SampleMod","mcversion":"1.7.10"}]"#)]);
        assert!(inspect_for(File::open(&path)?,&mut HashSet::new(),GameLine::Ornithe189).is_err());
        Ok(())
    }

    fn fixture(path: &Path, meta: &str) {
        jar(path, &[("fabric.mod.json", meta.as_bytes())]);
    }

    #[test]
    fn local_compatibility_fixtures() -> Result<()> {
        let Some(dir) = std::env::var_os("GORE_MOD_FIXTURES").map(PathBuf::from) else { return Ok(()); };
        let root = tempfile::tempdir()?;
        let data = root.path();
        let legacy = dir.join("forge-smoke/fixture.jar");
        let bridge = dir.join("forgecompat-1.1.11.jar");
        assert!(import(data, &bridge).is_err());
        import(data, &legacy)?;
        import_with_pin(data, &dir.join("packs-1.2.0.jar"), OFFICIAL_PACKS)?;
        let pins = crate::minecraft::fabric_jvm_arguments()?;
        let clean = stage(data, Some(Choice::Clean), &mut pins.clone())?.unwrap();
        assert_eq!(fs::read_dir(clean.path())?.count(), 0);
        let custom = stage(data, Some(Choice::TrustedOnce), &mut pins.clone())?.unwrap();
        assert!(custom.includes_official_packs());
        assert_eq!(fs::read_dir(custom.path())?.count(), 3);
        drop(custom);
        let normal = stage_with_bundled_packs(data,Some(Choice::Clean),&mut pins.clone())?.unwrap();
        assert_eq!(fs::read_dir(normal.path())?.count(),0);
        drop(normal);
        // A previous optional install is preserved on disk, not loaded twice.
        let prior=directory(data)?.join("mod-packs.jar");
        let old=fs::read(&prior)?;
        let with_built_in = stage_with_bundled_packs(data,Some(Choice::TrustedOnce),&mut pins.clone())?.unwrap();
        assert!(!with_built_in.includes_official_packs());
        assert_eq!(fs::read_dir(with_built_in.path())?.count(),2);
        assert_eq!(fs::read(prior)?,old);
        drop(with_built_in);
        let old = directory(data)?.join("mod-forgecompat.jar");
        assert!(!old.exists(), "managed bridges are not player mods");
        // Simulate upgrading an existing 0.1.5 profile. Don't duplicate the pinned bridge.
        fs::copy(&bridge, &old)?;
        let upgraded = stage(data, Some(Choice::TrustedOnce), &mut pins.clone())?.unwrap();
        assert_eq!(fs::read_dir(upgraded.path())?.count(), 3);
        assert!(!upgraded.path().join("gore-forgecompat.jar").exists());
        drop(upgraded);
        fs::write(&old, b"untrusted bridge")?;
        assert!(stage(data, Some(Choice::TrustedOnce), &mut pins.clone()).is_err());
        fs::remove_file(&old)?;
        let second = stage(data, Some(Choice::TrustedOnce), &mut pins.clone())?.unwrap();
        assert!(second.path().join("gore-forgecompat.jar").is_file());
        Ok(())
    }

    #[test]
    fn automatic_bridge_only_for_selected_forge() -> Result<()> {
        let Some(dir) = std::env::var_os("GORE_MOD_FIXTURES").map(PathBuf::from) else {return Ok(())};
        let d = tempfile::tempdir()?;
        let root = d.path();
        let sample = dir.join("forge-smoke/fixture.jar");
        let name = import_catalog(root, &[&sample], GameLine::Ornithe189, true)?;
        assert!(name.starts_with("legacyforge-"));
        let clean = stage(root, Some(Choice::Clean), &mut vec![])?.unwrap();
        assert!(!clean.path().join("gore-forgecompat.jar").exists());
        let custom = stage(root, Some(Choice::TrustedOnce), &mut vec![])?.unwrap();
        assert_eq!(fs::read(custom.path().join("gore-forgecompat.jar"))?, fs::read(dir.join("forgecompat-1.1.11.jar"))?);
        assert!(!directory(root)?.join("mod-forgecompat.jar").exists());
        assert!(import_catalog(root, &[&sample], GameLine::Ornithe1710, true).is_err());
        let fabric = tempfile::tempdir()?;
        let source= fabric.path().join("fabric.jar");
        fixture(&source, META);
        import(fabric.path(), &source)?;
        let ordinary=stage(fabric.path(), Some(Choice::TrustedOnce), &mut vec![])?.unwrap();
        assert!(!ordinary.path().join("gore-forgecompat.jar").exists());
        Ok(())
    }

    #[test]
    fn player_store_is_versioned_and_defaults_stay_clean() {
        let root = tempfile::tempdir().unwrap();
        let data = root.path();
        let source = data.join("test-source.jar");
        fixture(&source, META);
        let peers = data.join("player-mods/1.7.10");
        fs::create_dir_all(&peers).unwrap();
        fs::write(peers.join("other.jar"), b"inert").unwrap();
        assert_eq!(import(data, &source).unwrap(), "fixture");
        assert!(directory(data).unwrap().ends_with("player-mods/1.8.9"));
        assert_eq!(fs::read(peers.join("other.jar")).unwrap(), b"inert");
        let pristine = fs::read(&source).unwrap();
        assert!(import(data, &source).is_err());
        assert_eq!(fs::read(directory(data).unwrap().join("mod-fixture.jar")).unwrap(), pristine);
        let pins = crate::minecraft::fabric_jvm_arguments().unwrap();
        let mut clean_args = pins.clone();
        assert!(stage(data, None, &mut clean_args).unwrap().is_none());
        let clean = stage(data, Some(Choice::Clean), &mut clean_args).unwrap().unwrap();
        assert_eq!(fs::read_dir(clean.path()).unwrap().count(), 0);
        assert!(!clean.includes_official_packs());
        assert_eq!(&clean_args[..pins.len()], &pins);
        let mut mod_args = pins.clone();
        let custom = stage(data, Some(Choice::TrustedOnce), &mut mod_args).unwrap().unwrap();
        assert_ne!(clean.path(), custom.path());
        assert_eq!(&mod_args[..pins.len()], &pins);
        assert_eq!(fs::read(custom.path().join("player-000.jar")).unwrap(), pristine);
        assert!(!custom.includes_official_packs());
        assert!(!mod_args.iter().any(|arg| arg.contains("mod-fixture")));
    }

    #[test]
    fn bad_or_oversized_manual_mod_cannot_pollute_clean_play_and_leaves_no_snapshot() {
        let root = tempfile::tempdir().unwrap();
        let data = root.path();
        let folder = directory(data).unwrap();
        let path = folder.join("oversized.jar");
        fixture(&path, &"x".repeat(MAX_METADATA as usize + 1));
        let pins = crate::minecraft::fabric_jvm_arguments().unwrap();
        let mut args = pins.clone();
        assert!(stage(data, Some(Choice::TrustedOnce), &mut args).is_err());
        assert_eq!(args, pins);
        assert!(!fs::read_dir(data).unwrap().any(|entry| entry.unwrap().file_name().to_string_lossy().starts_with("play-mods-")));
        let clean = stage(data, Some(Choice::Clean), &mut args).unwrap().unwrap();
        assert_eq!(fs::read_dir(clean.path()).unwrap().count(), 0);
        assert!(path.is_file());
    }

    #[test]
    fn an_import_cannot_claim_another_player_mod_alias() {
        let root = tempfile::tempdir().unwrap();
        let first = root.path().join("good.jar");
        let later = root.path().join("alias.jar");
        fixture(&first, META);
        fixture(&later, &META.replace("\"id\":\"fixture\"", "\"id\":\"aliasmod\",\"provides\":[\"fixture\"]"));
        assert_eq!(import(root.path(), &first).unwrap(), "fixture");
        assert!(import(root.path(), &later).is_err());
        assert_eq!(sources(&directory(root.path()).unwrap()).unwrap().len(), 1);
        assert_eq!(fs::read(&first).unwrap(),
            fs::read(directory(root.path()).unwrap().join("mod-fixture.jar")).unwrap());
    }

    #[test]
    fn rejects_other_versions_loaders_bundle_collisions_and_archive_edges() {
        let root = tempfile::tempdir().unwrap();
        for (i, invalid) in [
            META.replace("1.8.9", "1.7.10"), META.replace("1.8.9", "~1.20"),
            META.replace("1.8.9", ">=1.20 <1.22"), META.replace("1.8.9", "*"),
            META.replace(">=0.17.0", ">=0.20.0"), META.replace(">=8", ">=26"),
            META.replace("\"environment\":\"client\"", "\"environment\":\"server\""),
            META.replace("\"minecraft\":\"1.8.9\"", "\"minecraft\":\"1.8.9\",\"forge\":\">=1\""),
            META.replace("\"environment\":\"client\"", "\"environment\":\"client\",\"jars\":[{\"file\":\"lib.jar\"}]"),
            META.replace("\"environment\":\"client\"", "\"environment\":\"client\",\"breaks\":{\"minecraft\":\"1.8.x\"}"),
            META.replace("\"environment\":\"client\"", "\"environment\":\"client\",\"provides\":[\"osl-resource-loader\"]"),
            META.replace("\"id\":\"fixture\"", "\"id\":\"pylon\""),
            META.replace("\"minecraft\":\"1.8.9\"", "\"minecraft\":\"1.7.10\",\"minecraft\":\"1.8.9\""),
        ].into_iter().enumerate() {
            let path = root.path().join(format!("invalid-{i}.jar"));
            fixture(&path, &invalid);
            assert!(import(root.path(), &path).is_err(), "{invalid}");
        }
        for (i, entries) in [
            vec![("mcmod.info", b"[]".as_slice())],
            vec![("fabric.mod.json", META.as_bytes()), ("FABRIC.MOD.JSON", META.as_bytes())],
            vec![("fabric.mod.json", META.as_bytes()), ("../outside.txt", b"inert".as_slice())],
            vec![("fabric.mod.json", META.as_bytes()), ("files\\bad.txt", b"inert".as_slice())],
        ].into_iter().enumerate() {
            let path = root.path().join(format!("invalid-zip-{i}.jar"));
            jar(&path, &entries);
            assert!(import(root.path(), &path).is_err());
        }
        assert!(sources(&directory(root.path()).unwrap()).unwrap().is_empty());
    }

    #[test]
    fn earlier_official_packs_does_not_block_play_or_imports() {
        let Some(old) = std::env::var_os("GORE_QA_EARLIER_PACKS_JAR") else { return; };
        let root = tempfile::tempdir().unwrap();
        let store = directory(root.path()).unwrap();
        fs::copy(&old, store.join("mod-packs.jar")).unwrap();
        let mod_jar = root.path().join("other.jar");
        fixture(&mod_jar, META);
        import(root.path(), &mod_jar).unwrap();
        let staged = stage_with_bundled_packs(root.path(), Some(Choice::TrustedOnce), &mut Vec::new()).unwrap().unwrap();
        assert!(!staged.includes_official_packs());
        assert_eq!(fs::read_dir(staged._temp.path()).unwrap().count(), 1);
        assert!(store.join("mod-packs.jar").exists());
        println!("earlier packs checked");
    }

    #[test]
    fn official_packs_pin_cannot_be_spoofed_by_compatible_inert_metadata() {
        let root = tempfile::tempdir().unwrap();
        let path = root.path().join("not-official.jar");
        fixture(&path, &META.replace("\"id\":\"fixture\"", "\"id\":\"packs\""));
        assert!(import(root.path(), &path).is_err());
        assert!(import_with_pin(root.path(), &path, OFFICIAL_PACKS).is_err());
        assert!(sources(&directory(root.path()).unwrap()).unwrap().is_empty());

        // Optional exact public publisher artifact only. Never start a JVM or load classes.
        let Some(actual) = std::env::var_os("GORE_QA_OFFICIAL_PACKS_JAR") else { return; };
        assert_eq!(import_with_pin(root.path(), Path::new(&actual), OFFICIAL_PACKS).unwrap(), "packs");
        let staged = stage(root.path(), Some(Choice::TrustedOnce), &mut Vec::new()).unwrap().unwrap();
        assert!(staged.includes_official_packs());
    }

    #[test]
    fn supported_ranges_and_or_lists_are_explicit_and_case_insensitive_zip_names_are_unique() {
        let root = tempfile::tempdir().unwrap();
        let path = root.path().join("version-list.jar");
        fixture(&path, &META.replace("\"1.8.9\"", "[\"1.7.10\", \">=1.8.9 <1.9\"]"));
        let mut seen = HashSet::new();
        assert_eq!(inspect(File::open(&path).unwrap(), &mut seen).unwrap(), "fixture");
        assert!(inspect(File::open(path).unwrap(), &mut seen).is_err());
        assert!(include_str!("../ornithe.json").contains("fabric-loader-0.19.5-1.8.9-ornithe-gen2"));
    }


    #[test]
    fn legacy_catalog_keeps_one_id_in_two_isolated_version_stores() {
        let root = tempfile::tempdir().unwrap();
        let modern = root.path().join("fixture-modern.jar");
        let legacy = root.path().join("fixture-legacy.jar");
        fixture(&modern, META);
        fixture(&legacy, &META.replace("\"1.8.9\"", "\"1.7.10\""));
        assert!(import_for(root.path(), &modern, GameLine::Ornithe1710).is_err());
        assert!(import_for(root.path(), &legacy, GameLine::Ornithe189).is_err());
        assert_eq!(import(root.path(), &modern).unwrap(), "fixture");
        assert_eq!(import_for(root.path(), &legacy, GameLine::Ornithe1710).unwrap(), "fixture");
        let a = directory_for(root.path(), GameLine::Ornithe189).unwrap();
        let b = directory_for(root.path(), GameLine::Ornithe1710).unwrap();
        assert!(a.ends_with("player-mods/1.8.9"));
        assert!(b.ends_with("player-mods/1.7.10"));
        assert_ne!(a, b);
        assert_eq!(fs::read(a.join("mod-fixture.jar")).unwrap(), fs::read(modern).unwrap());
        assert_eq!(fs::read(b.join("mod-fixture.jar")).unwrap(), fs::read(legacy).unwrap());
    }

    #[test]
    fn legacy_catalog_rejects_foreign_loader_bundled_ids_and_packs() {
        use GameLine::Ornithe1710;
        let root = tempfile::tempdir().unwrap();
        let v = META.replace("\"1.8.9\"", "\"1.7.10\"");
        for (i, invalid) in [
            v.replace("\"id\":\"fixture\"", "\"id\":\"gore_client_1710\""),
            v.replace("\"id\":\"fixture\"", "\"id\":\"wiped_client\""),
            v.replace("\"id\":\"fixture\"", "\"id\":\"gore_client\""),
            v.replace("\"id\":\"fixture\"", "\"id\":\"celeritas\""),
            v.replace("\"id\":\"fixture\"", "\"id\":\"pylon\""),
            v.replace("\"id\":\"fixture\"", "\"id\":\"gore_pylon_abi\""),
            v.replace("\"id\":\"fixture\"", "\"id\":\"packs\""),
            v.replace("\"version\":\"1.0\"", "\"version\":\"1.0\",\"provides\":[\"packs\"]"),
            v.replace("\"minecraft\":\"1.7.10\"", "\"minecraft\":\"1.7.10\",\"osl-keybinds\":\">=0.3\""),
            v.replace("\"minecraft\":\"1.7.10\"", "\"minecraft\":\"1.7.10\",\"quilt_loader\":\">=1\""),
            v.replace(">=0.17.0", ">=0.20.0"),
            v.replace(">=8", ">=26"),
        ].into_iter().enumerate() {
            let path = root.path().join(format!("held-{i}.jar"));
            fixture(&path, &invalid);
            assert!(import_for(root.path(), &path, Ornithe1710).is_err(), "{invalid}");
        }
        let forged = root.path().join("forge-only.jar");
        jar(&forged, &[("mcmod.info", b"[]")]);
        assert!(import_for(root.path(), &forged, Ornithe1710).is_err());
        assert!(sources(&directory_for(root.path(), Ornithe1710).unwrap()).unwrap().is_empty());
    }

    #[test]
    fn legacy_play_uses_only_its_game_folder_and_cleans_up() {
        use GameLine::Ornithe1710;
        let root = tempfile::tempdir().unwrap();
        let source = root.path().join("old.jar");
        fixture(&source, &META.replace("\"1.8.9\"", "\"1.7.10\""));
        let sibling = directory(root.path()).unwrap();
        fs::write(sibling.join("other-version.jar"), b"inert").unwrap();
        assert_eq!(import_for(root.path(), &source, Ornithe1710).unwrap(), "fixture");
        let game = root.path().join("game");
        let mods = game.join("mods");
        fs::create_dir_all(&mods).unwrap();
        fs::write(mods.join("gore-client-1710.jar"), b"core").unwrap();
        {
            let snapshot = stage_legacy(root.path(), &game, &["gore-client-1710.jar"]).unwrap();
            assert_eq!(snapshot.paths.len(), 1);
            assert_eq!(fs::read(&snapshot.paths[0]).unwrap(), fs::read(&source).unwrap());
        }
        assert_eq!(fs::read_dir(&mods).unwrap().count(), 1);
        // The normal 1.7.10 set: every Gore file has to be there, and nothing unknown.
        let velox = crate::minecraft::gore1710::managed_mods(true);
        assert!(stage_legacy(root.path(), &game, velox).is_err());
        for name in velox { fs::write(mods.join(name), b"core").unwrap(); }
        {
            let snapshot = stage_legacy(root.path(), &game, velox).unwrap();
            assert_eq!(snapshot.paths.len(), 1);
            assert_eq!(fs::read_dir(&mods).unwrap().count(), velox.len() + 1);
        }
        assert_eq!(fs::read_dir(&mods).unwrap().count(), velox.len());
        fs::write(mods.join("unknown.jar"), b"other").unwrap();
        assert!(stage_legacy(root.path(), &game, velox).is_err());
        assert_eq!(fs::read_dir(&mods).unwrap().count(), velox.len() + 1);
        let baseline = vec!["-Dfabric.gameVersion=1.7.10".to_owned(), "-Dfabric.fixPackageAccess=true".to_owned()];
        let mut args = baseline.clone();
        assert!(stage_for(root.path(), Ornithe1710, Some(Choice::Clean), &mut args).unwrap().is_none());
        assert_eq!(args, baseline);
        assert!(stage_for(root.path(), Ornithe1710, Some(Choice::TrustedOnce), &mut args).is_err());
        assert_eq!(args, baseline);
        assert!(!fs::read_dir(root.path()).unwrap().any(|e| e.unwrap().file_name().to_string_lossy().starts_with("play-mods-")));

        for override_arg in [
            "-Dfabric.addMods=unreviewed", "-Dfabric.modsFolder", "-Dfabric.modsFolder=unreviewed",
            "-Dfabric.gameJarPath=unreviewed", "-Dfabric.gameJarPath.client=unreviewed",
            "-Dfabric.configDir=unreviewed", "-Dfabric.gameJarPath.server=unreviewed",
            "-Dfabric.gameVersion=1.8.9", "-Dfabric.fixPackageAccess=false",
        ] {
            let mut args = baseline.clone();
            args.push(override_arg.to_owned());
            let expected = args.clone();
            assert!(stage_for(root.path(), Ornithe1710, Some(Choice::Clean), &mut args).is_err());
            assert_eq!(args, expected);
        }
        let mut not_the_legacy_profile = vec!["-Dfabric.gameVersion=1.8.9".to_owned()];
        assert!(stage_for(root.path(), Ornithe1710, Some(Choice::Clean), &mut not_the_legacy_profile).is_err());
    }

    #[test]
    fn only_explicit_unmeasured_packaged_play_can_opt_in() {
        let root = tempfile::tempdir().unwrap();
        let client = root.path().join("gore-client.jar");
        fs::write(&client, b"fixture").unwrap();
        let canonical = dunce::canonicalize(&client).unwrap();
        let pick = |args: &[&str], mode: Mode| -> Result<Option<Choice>> {
            let cli = Cli::try_parse_from(std::iter::once("gore").chain(args.iter().copied()))?;
            select(&cli.action, mode, Some(&canonical), &client)
        };
        let once = ["play", "--trust-custom-mods"];
        assert_eq!(pick(&["play"], Mode::Play).unwrap(), Some(Choice::Clean));
        assert_eq!(pick(&once, Mode::Play).unwrap(), Some(Choice::TrustedOnce));
        assert!(pick(&once, Mode::Demo).is_err());
        // Standard excludes the instance's own mods folder and never accepts custom mods.
        assert_eq!(pick(&["play", "--profile", "standard"], Mode::Play).unwrap(), Some(Choice::Clean));
        assert!(pick(&["play", "--trust-custom-mods", "--profile", "standard"], Mode::Play).is_err());
        assert!(pick(&["play", "--trust-custom-mods", "--profile", "experimental"], Mode::Play).is_err());
        assert!(pick(&["play", "--trust-custom-mods", "--capture-frames", "2000"], Mode::Play).is_err());
        for command in ["demo", "benchmark", "install", "trial"] {
            assert!(pick(&[command, "--trust-custom-mods"], Mode::Play).is_err());
        }
    }
}
