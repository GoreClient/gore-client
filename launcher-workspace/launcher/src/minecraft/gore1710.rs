//! Staged for review only. Copy into the new native-launcher branch as
//! launcher/src/minecraft/gore1710.rs; do not dispatch it from the legacy entry point.
//! The signed managed-bundle reader must verify and supply the embedded Gore JAR.
use super::{asset_downloads, json};
use crate::download::{Artifact, FetchBatch, check_sum, relative};
use anyhow::{Context, Result, ensure};
use reqwest::{Url, redirect::Policy, blocking::Client};
use serde::Deserialize;
use sha2::{Digest, Sha256};
use std::{
    collections::{BTreeMap, BTreeSet},
    env,
    ffi::OsString,
    fs::{self, File},
    io::{self, Read, Write},
    path::{Component, Path, PathBuf},
};
use tempfile::{NamedTempFile, TempDir};

mod custody { include!("../vendor_jbr_windows.inc.rs"); }
#[path = "gore1710_preview.rs"]
mod preview;
const PRIVATE_018_CONSOLIDATED: (&str, u64) = (
    "7e7f7dd47ce69f271ad2c85e12ccd73f90a64e944738706d5c3768926e9761c9", 3_552_064,
);

pub(crate) const VERSION_1710: &str = "1.7.10";
pub(crate) const PAYLOAD_MEMBER: &str = "client/gore-client-1710.jar";
const CLIENT_SHA: &str = "a4fc2284657544e0f4bcc964f927c2fda3e3a205178ed1d5d58883aaf9780cce";
const MOD_SHA: &str = "c3b37e51ee8bde72dac6f271c6d50f19e970eb3ff1f4245710aeb591bfe8d581";
const INDEX_SHA: &str = "48d191b37f391edfcdc77c51f2dce7ee4a9a97c48c0069af5b4f93a25c698f4f";
const PROFILE_DIR: &str = "home/Desktop/gore-client-1710/runtime/instances/gore-1710/game";
const MAIN_CLASS: &str = "net.fabricmc.loader.impl.launch.knot.KnotClient";
const GAME_ARGS: &[&str] = &[
    "--username", "${auth_player_name}", "--version", "${version_name}",
    "--gameDir", "${game_directory}", "--assetsDir", "${assets_root}",
    "--assetIndex", "${assets_index_name}", "--uuid", "${auth_uuid}",
    "--accessToken", "${auth_access_token}", "--userProperties", "${user_properties}",
    "--userType", "${user_type}",
];
const JVM_ARGS: &[&str] = &["-Dfabric.fixPackageAccess=true", "-Dfabric.gameVersion=1.7.10"];

#[derive(Deserialize)]
struct Manifest {
    schema: u32,
    id: String,
    version: String,
    status: String,
    windows_x86_64: bool,
    updater_enabled: bool,
    publish_enabled: bool,
    virtual_assets: bool,
    asset_count: usize,
    asset_index: String,
    main_class: String,
    jvm_args: Vec<String>,
    game_args: Vec<String>,
    local_path: String,
    client: Artifact,
    index: Artifact,
    logging: Artifact,
    libraries: Vec<Library>,
    natives: Vec<Native>,
    managed_mod: BundledMod,
}
#[derive(Deserialize)]
struct Library {
    id: String,
    role: Role,
    #[serde(flatten)]
    artifact: Artifact,
}
#[derive(Clone, Copy, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
enum Role { Base, Loader, Native }
#[derive(Deserialize)]
struct Native { name: String, from: String, sha256: String }
#[derive(Deserialize)]
struct BundledMod { key: String, id: String, sha256: String, bytes: usize }

pub(crate) struct Managed1710 {
    pub home: PathBuf,
    pub game: PathBuf,
    pub assets: PathBuf,
    pub appdata: PathBuf,
    pub localappdata: PathBuf,
    pub tmp: PathBuf,
    pub logs: PathBuf,
    pub classpath: OsString,
    pub jvm: Vec<OsString>,
    pub game_arguments: Vec<String>,
    pub main_class: String,
    // Release file/directory holds before deleting the staging TempDir.
    _runtime_holds: Vec<File>,
    /// Keep this handle until the owned JVM has exited.
    pub natives: TempDir,
}

fn validate_embedded_plan() -> Result<Manifest> {
    let data: Manifest = serde_json::from_str(include_str!("managed1710.json"))?;
    ensure!(data.schema == 1 && data.id == "gore-1710-win64" && data.version == VERSION_1710
        && data.windows_x86_64 && data.status == "INTEGRATION_CANDIDATE_NOT_PUBLIC"
        && !data.updater_enabled && !data.publish_enabled && !data.virtual_assets
        && data.asset_count == 674 && data.asset_index == VERSION_1710 && data.local_path == PROFILE_DIR
        && data.main_class == MAIN_CLASS
        && data.jvm_args.iter().map(String::as_str).eq(JVM_ARGS.iter().copied())
        && data.game_args.iter().map(String::as_str).eq(GAME_ARGS.iter().copied()),
        "invalid embedded 1.7.10 launch plan");
    ensure!(data.client.sum == CLIENT_SHA && data.client.size == Some(5_256_245)
        && data.index.sum == INDEX_SHA
        && data.managed_mod.key == PAYLOAD_MEMBER && data.managed_mod.id == "gore_client_1710"
        && data.managed_mod.sha256 == MOD_SHA && data.managed_mod.bytes == 5633893,
        "invalid 1.7.10 artifact identity");
    ensure!(data.libraries.len() == 45 && data.libraries.iter().filter(|a| a.role == Role::Native).count() == 4
        && data.libraries.iter().filter(|a| a.role == Role::Loader).count() == 8 && data.natives.len() == 9,
        "unexpected runtime classpath");
    let mut ids = BTreeSet::new();
    let mut paths = BTreeSet::new();
    for a in [&data.client, &data.index, &data.logging].into_iter().chain(data.libraries.iter().map(|l| &l.artifact)) {
        let file = a.path.as_deref().context("artifact filename is missing")?;
        relative(file)?;
        check_sum(&a.sum, 64)?;
        ensure!(a.size.is_some_and(|n| n > 0 && n < 64 * 1024 * 1024), "invalid artifact size");
        let uri = reqwest::Url::parse(&a.url)?;
        ensure!(uri.scheme() == "https" && uri.username().is_empty() && uri.password().is_none()
            && uri.port().is_none() && uri.query().is_none() && uri.fragment().is_none()
            && matches!(uri.host_str(), Some("libraries.minecraft.net" | "maven.fabricmc.net" |
                "maven.ornithemc.net" | "maven.legacyfabric.net" | "launchermeta.mojang.com" | "launcher.mojang.com")),
            "not an approved upstream 1.7.10 artifact origin");
        ensure!(paths.insert(file.to_ascii_lowercase()), "duplicate 1.7.10 artifact path");
    }
    for lib in &data.libraries {
        ensure!(ids.insert((lib.id.as_str(), matches!(lib.role, Role::Native))), "duplicate library identity");
    }
    let mut basename = BTreeSet::new();
    for native in &data.natives {
        check_sum(&native.sha256, 64)?;
        let name = relative(&native.name)?;
        ensure!(name.components().count() == 1 && native.name.to_ascii_lowercase().ends_with(".dll")
            && basename.insert(native.name.to_ascii_lowercase()) &&
            data.libraries.iter().any(|l| l.role == Role::Native && l.id == native.from),
            "invalid native extraction member");
    }
    Ok(data)
}

fn reject_alias(metadata: &fs::Metadata) -> bool {
    #[cfg(windows)]
    {
        use std::os::windows::fs::MetadataExt;
        metadata.file_attributes() & 0x400 != 0
    }
    #[cfg(not(windows))]
    {
        metadata.file_type().is_symlink()
    }
}

fn under(root: &Path, child: &Path, directory: bool) -> Result<PathBuf> {
    let pieces: Vec<_> = child.components().collect();
    ensure!(!pieces.is_empty(), "empty managed path");
    let mut p = root.to_path_buf();
    let count = pieces.len();
    for (i, piece) in pieces.into_iter().enumerate() {
        let Component::Normal(segment) = piece else {
            anyhow::bail!("1.7.10 path escaped the private root");
        };
        p.push(segment);
        let needs_dir = i + 1 < count || directory;
        match fs::symlink_metadata(&p) {
            Ok(meta) => ensure!(!reject_alias(&meta) && if needs_dir { meta.is_dir() } else { meta.is_file() },
                "non-ordinary entry in 1.7.10 profile: {}", p.display()),
            Err(e) if e.kind() == io::ErrorKind::NotFound => {
                if needs_dir {
                    fs::create_dir(&p)?;
                    let meta = fs::symlink_metadata(&p)?;
                    ensure!(meta.is_dir() && !reject_alias(&meta), "directory alias while staging");
                }
            }
            Err(e) => return Err(e.into()),
        }
    }
    ensure!(p.starts_with(root), "managed path escaped");
    Ok(p)
}

fn hash(bytes: &[u8]) -> String {
    format!("{:x}", Sha256::digest(bytes))
}

/// Gore's own files in the 1.7.10 mods folder. The player's one-launch copies go beside them.
pub(crate) const fn managed_mods(velox: bool) -> &'static [&'static str] {
    if velox { &preview::NAMES } else { &["gore-client-1710.jar"] }
}

/// A one-launch copy of a player's mod that an interrupted game left behind. Keep its bytes
/// outside loader discovery and never reuse it as consent to run code.
fn set_aside_leftover(item: &Path) -> Result<bool> {
    let name = item.file_name().context("mod name")?;
    let token = name.to_str().and_then(|s| s.strip_prefix("gore-once-")).and_then(|s| s.strip_suffix(".jar"));
    let meta = fs::symlink_metadata(item)?;
    if !(token.is_some_and(|s| s.len() == 6 && s.bytes().all(|b| b.is_ascii_alphanumeric()))
        && meta.is_file() && !reject_alias(&meta)) { return Ok(false); }
    let game = item.parent().and_then(Path::parent).context("game directory")?;
    let recovery = tempfile::Builder::new().prefix("recovered-").tempdir_in(game)?;
    fs::rename(item, recovery.path().join(name))?;
    let _ = recovery.keep();
    Ok(true)
}

/// Up to 0.1.20 "With mods" played in the folder of the old engine. Bring what is missing over once.
/// Worlds, resource packs and the settings of the player's own mods only: options.txt and Gore's own
/// settings belong to shared_options. The old folder stays as it is, and nothing in the new one is replaced.
pub(crate) fn carry_over_modded(data: &Path, game: &Path) {
    let old = data.join("gore-1710-layout-v1").join(PROFILE_DIR);
    match carry_over(&old, game) {
        Ok(0) => {}
        Ok(n) => eprintln!("event=modded_1710_carried items={n}"),
        Err(_) => eprintln!("event=modded_1710_carry_failed"), // tried again at the next start
    }
}

fn carry_over(old: &Path, game: &Path) -> Result<usize> {
    let done = game.join("gore-carried-with-mods-v1");
    if fs::symlink_metadata(&done).is_ok() || old == game { return Ok(0); }
    let plain = |path: &Path| fs::symlink_metadata(path).ok().filter(|m| !reject_alias(m));
    let mut moved = 0;
    if plain(old).is_some_and(|m| m.is_dir()) {
        let mut wanted = Vec::new();
        for folder in ["saves", "resourcepacks", "config"] {
            if !plain(&old.join(folder)).is_some_and(|m| m.is_dir()) { continue; }
            for entry in fs::read_dir(old.join(folder))? {
                let item = Path::new(folder).join(entry?.file_name());
                if item != Path::new("config/gore-1710") { wanted.push(item); }
            }
        }
        let work = tempfile::Builder::new().prefix("carry-").tempdir_in(game)?;
        for (n, item) in wanted.iter().enumerate() {
            let target = game.join(item);
            if plain(&old.join(item)).is_none() || fs::symlink_metadata(&target).is_ok() { continue; }
            // Complete copy first, then one rename: an interrupted copy never looks like a whole world.
            let copy = work.path().join(n.to_string());
            copy_plain(&old.join(item), &copy)?;
            if let Some(parent) = item.parent().filter(|p| !p.as_os_str().is_empty()) { under(game, parent, true)?; }
            fs::rename(&copy, &target)?;
            moved += 1;
        }
    }
    File::create(&done)?;
    Ok(moved)
}

/// Ordinary files and folders only. Links are left out.
fn copy_plain(from: &Path, to: &Path) -> Result<()> {
    let meta = fs::symlink_metadata(from)?;
    if reject_alias(&meta) { return Ok(()); }
    if meta.is_dir() {
        fs::create_dir(to)?;
        for entry in fs::read_dir(from)? {
            let entry = entry?;
            copy_plain(&entry.path(), &to.join(entry.file_name()))?;
        }
    } else if meta.is_file() { fs::copy(from, to)?; }
    Ok(())
}

fn stage_managed_mod(path: &Path, supplied: &[u8], info: &BundledMod) -> Result<()> {
    ensure!(supplied.len() == info.bytes && hash(supplied) == info.sha256, "missing or wrong bundled 1.7.10 client");
    let folder = path.parent().context("mod needs a parent directory")?;
    for entry in fs::read_dir(folder)? {
        let item = entry?;
        if item.path() != path {
            ensure!(set_aside_leftover(&item.path())?, "unexpected file in the managed 1.7.10 mods folder");
        }
    }
    if path.exists() {
        let m = fs::symlink_metadata(path)?;
        let length = m.len();
        ensure!(m.is_file() && !reject_alias(&m) && length <= 64 * 1024 * 1024, "unexpected managed 1.7.10 file");
        let mut old_bytes = Vec::with_capacity(length as usize);
        custody::held_file(path)?.take(length + 1).read_to_end(&mut old_bytes)?;
        ensure!(old_bytes.len() as u64 == length, "managed 1.7.10 file length changed");
        let old = hash(&old_bytes);
        if old == info.sha256 {return Ok(())}
        let known = length <= 1024 * 1024 && (old=="c2c60dafeddafba90877fb23c8f7dee3a40ce585fe288e6c8b957c4f3686e821"
            || old=="21d53ab48ae8b89867a02b7acd3186353cf97801f026274d0fa8c487aa2c8a04"
            || old=="708f553c3a161cf520d3d355948e885312f15d1433f1cf114c6ed7bec62bd31e"
            || old=="85c458096612a21a98e9c74d994e84112256d78193a8191caee8e44061112535")
            || (length == PRIVATE_018_CONSOLIDATED.1 && old == PRIVATE_018_CONSOLIDATED.0);
        if !known {
            // The copy of an earlier release, or a changed file. Keep it outside loader discovery, never run it.
            let recovery = tempfile::Builder::new().prefix("recovered-").tempdir_in(folder.parent().context("game directory")?)?;
            fs::rename(path, recovery.path().join(path.file_name().context("mod name")?))?;
            let _ = recovery.keep();
        }
        let mut next=NamedTempFile::new_in(folder)?;
        next.write_all(supplied)?;
        next.as_file().sync_all()?;
        next.persist(path)?;
        return Ok(());
    }
    let mut temp = NamedTempFile::new_in(folder)?;
    temp.write_all(supplied)?;
    temp.as_file().sync_all()?;
    temp.persist_noclobber(path)?;
    Ok(())
}

fn stage_exact_natives(root: &Path, data: &Manifest, paths: &BTreeMap<&str, PathBuf>) -> Result<TempDir> {
    let native_parent = under(root, Path::new("native-runs"), true)?;
    let natives = tempfile::Builder::new().prefix("win64-").tempdir_in(native_parent)?;
    for native in &data.natives {
        let archive = File::open(paths.get(native.from.as_str()).context("native archive absent")?)?;
        let mut zip = zip::ZipArchive::new(archive)?;
        let mut entry = zip.by_name(&native.name)?;
        ensure!(entry.is_file() && entry.size() <= 48 * 1024 * 1024, "invalid native entry size");
        let mut bytes = Vec::with_capacity(entry.size() as usize);
        (&mut entry).take(48 * 1024 * 1024 + 1).read_to_end(&mut bytes)?;
        ensure!(hash(&bytes) == native.sha256, "1.7.10 native DLL digest mismatch");
        File::options().write(true).create_new(true).open(natives.path().join(&native.name))?.write_all(&bytes)?;
    }
    Ok(natives)
}

fn property(name: &str, value: &Path) -> OsString {
    let mut out = OsString::from(name);
    out.push(value);
    out
}

/// No account access, game process, updater, or shared cache in this preparation.
/// The caller supplies the already verified embedded payload from the same launcher.
/// It must own the overall installation/launch lock and pass the canonical existing app data root.
pub(crate) fn vendor_http() -> Result<Client> {
    fn admissible(previous: &Url, next: &Url) -> bool {
        if next.scheme() != "https" || next.port().is_some() || !next.username().is_empty()
            || next.password().is_some() || next.query().is_some() || next.fragment().is_some() {
            return false;
        }
        match (previous.host_str(), next.host_str()) {
            (Some("launcher.mojang.com"), Some("piston-data.mojang.com"))
            | (Some("launchermeta.mojang.com"), Some("piston-meta.mojang.com")) =>
                previous.path() == next.path(),
            (Some("maven.legacyfabric.net"), Some("repo.legacyfabric.net")) =>
                next.path().strip_prefix("/legacyfabric") == Some(previous.path()),
            _ => false,
        }
    }
    Ok(Client::builder().https_only(true)
        .redirect(Policy::custom(|attempt| {
            if attempt.previous().len() == 1 && admissible(&attempt.previous()[0], attempt.url()) {
                attempt.follow()
            } else { attempt.error("unexpected 1.7.10 vendor redirect") }
        }))
        .connect_timeout(std::time::Duration::from_secs(15))
        .timeout(std::time::Duration::from_secs(180)).build()?)
}

fn preserve_bytes(path: &Path, expected: &str, length: u64) -> Result<File> {
    let mut held = custody::held_file(path)?;
    ensure!(held.metadata()?.len() == length, "runtime length changed after staging");
    let mut digest = Sha256::new();
    let n = io::copy(&mut (&mut held).take(length + 1), &mut digest)?;
    ensure!(n == length && format!("{:x}", digest.finalize()) == expected, "runtime identity changed after staging");
    Ok(held)
}

pub(crate) fn prepare(
    https: &Client,
    canonical_app_data: &Path,
    bundled_gore: &[u8],
) -> Result<Managed1710> {
    prepare_profile(https, canonical_app_data, bundled_gore, None)
}

#[cfg(feature = "gore-1710-celeritas-preview")]
pub(crate) fn prepare_preview(
    https: &Client,
    canonical_app_data: &Path,
    bundled_gore: &[u8],
    active_bundle: &Path,
    publisher: &crate::vendor_pylon::Lease,
) -> Result<Managed1710> {
    let selected = preview::Preview::verify(active_bundle, publisher)?;
    prepare_profile(https, canonical_app_data, bundled_gore, Some(&selected))
}

fn prepare_profile(
    https: &Client,
    canonical_app_data: &Path,
    bundled_gore: &[u8],
    performance: Option<&preview::Preview>,
) -> Result<Managed1710> {
    ensure!(cfg!(all(windows, target_arch = "x86_64")), "1.7.10 candidate verified on Windows x64 only");
    ensure!(canonical_app_data.is_absolute() && dunce::canonicalize(canonical_app_data)? == canonical_app_data,
        "requires a canonical, existing managed application directory");
    let mut data = validate_embedded_plan()?;
    if performance.is_some() {
        let providers = data.libraries.iter().filter(|a| a.id.starts_with("org.lwjgl.") || a.id.starts_with("it.unimi.dsi:fastutil:"))
            .map(|a| a.id.as_str()).collect::<BTreeSet<_>>();
        ensure!(providers == BTreeSet::from(preview::EXCLUDE), "not the exact legacy LWJGL and fastutil provider set");
        data.libraries.retain(|a| !preview::EXCLUDE.contains(&a.id.as_str()));
        let provider_natives = data.natives.iter().filter(|n| n.from == preview::EXCLUDE[2])
            .map(|a| a.name.as_str()).collect::<BTreeSet<_>>();
        ensure!(provider_natives == BTreeSet::from(preview::EXCLUDE_NATIVE), "wrong legacy LWJGL native provider");
        data.natives.retain(|n| n.from != preview::EXCLUDE[2]);
        ensure!(data.natives.len() == 7 && data.libraries.len() == 41, "wrong 1.7.10 Performance closure");
    }
    // Refuse a missing or non-matching embedded mod before downloads.
    ensure!(bundled_gore.len() == data.managed_mod.bytes && hash(bundled_gore) == data.managed_mod.sha256,
        "embed the exact verified Gore 1.7.10 mod in the managed release");
    let storage = under(canonical_app_data, Path::new("gore-1710-layout-v1"), true)?;
    // No preview mods/caches in Standard or in users' ordinary Minecraft.
    // A separate parent leaves the existing Java PortFolders guard untouched.
    #[cfg(not(feature = "gore-1710-stage04-private-qa"))]
    let root = if performance.is_some() {
        under(canonical_app_data, Path::new("gore-1710-performance-018-v1"), true)?
    } else { storage.clone() };
    #[cfg(feature = "gore-1710-stage04-private-qa")]
    let root = under(canonical_app_data, Path::new(if performance.is_some() {
        "gore-1710-parity-4ef-stage04-b-v1"
    } else { "gore-1710-parity-4ef-stock-a-v1" }), true)?;
    let home = under(&root, Path::new("home"), true)?;
    let appdata = under(&root, Path::new("home/AppData/Roaming"), true)?;
    let localappdata = under(&root, Path::new("home/AppData/Local"), true)?;
    let tmp = under(&root, Path::new("tmp"), true)?;
    let game = under(&root, relative(PROFILE_DIR)?, true)?;
    let assets = under(&storage, Path::new("assets"), true)?;
    let logs = under(&game, Path::new("launcher-logs"), true)?;
    let mods_path = under(&game, Path::new("mods/gore-client-1710.jar"), false)?;
    let file_for = |artifact: &Artifact| -> Result<PathBuf> {
        let path = artifact.path.as_deref().context("artifact filename absent")?;
        under(&storage, relative(path)?, false)
    };
    let client = file_for(&data.client)?;
    let index = file_for(&data.index)?;
    let logging = file_for(&data.logging)?;
    let mut downloads = vec![(data.client.clone(), client.clone()), (data.index.clone(), index.clone()), (data.logging.clone(), logging.clone())];
    let mut classpath = Vec::new();
    let mut archive_paths = BTreeMap::new();
    for library in &data.libraries {
        let file = file_for(&library.artifact)?;
        if library.role == Role::Native {
            archive_paths.insert(library.id.as_str(), file.clone());
        } else {
            classpath.push(file.clone());
        }
        downloads.push((library.artifact.clone(), file));
    }
    #[cfg(not(feature = "gore-1710-stage04-private-qa"))]
    let batch = FetchBatch::new(https)?;
    #[cfg(not(feature = "gore-1710-stage04-private-qa"))]
    batch.fetch_all(&downloads)?;
    #[cfg(feature = "gore-1710-stage04-private-qa")]
    let mut qa_cache_holds = {
        let _ = https; // constructing the vendor client is harmless; never invoke its fetch path here
        hold_1710_qa_cache(&downloads)?
    };
    let object_downloads = asset_downloads(&assets, json(&index)?)?;
    ensure!(object_downloads.len() == data.asset_count, "unexpected 1.7.10 asset object count");
    for (_, target) in &object_downloads {
        under(&storage, target.strip_prefix(&storage)?, false)?;
    }
    #[cfg(not(feature = "gore-1710-stage04-private-qa"))]
    batch.fetch_all(&object_downloads)?;
    #[cfg(feature = "gore-1710-stage04-private-qa")]
    qa_cache_holds.extend(hold_1710_qa_cache(&object_downloads)?);
    let mods_dir = mods_path.parent().context("managed mod path")?;
    let mut preview_holds = if let Some(selected) = performance {
        ensure!(classpath.len()==38 && archive_paths.len()==3, "incorrect legacy Performance classpath");
        classpath.push(selected.fastutil.clone());
        preview::roster(mods_dir, selected, bundled_gore, &data.managed_mod.sha256)?
    } else {
        stage_managed_mod(&mods_path, bundled_gore, &data.managed_mod)?;
        Vec::new()
    };
    let natives = stage_exact_natives(&root, &data, &archive_paths)?;
    // Default loader enumeration and the exact classpath inputs must stay
    // bounded across JVM bootstrap. Hold ordinary files and directory chains.
    let mut leases = custody::hold_chain(&game)?;
    #[cfg(feature = "gore-1710-stage04-private-qa")]
    leases.append(&mut qa_cache_holds);
    if performance.is_some() {
        leases.extend(custody::hold_chain(&storage)?);
    }
    leases.push(custody::held_dir(mods_path.parent().context("managed mod path")?)?);
    leases.push(custody::held_dir(natives.path())?);
    for (a, path) in &downloads {
        leases.push(preserve_bytes(path, &a.sum, a.size.context("runtime input length")?)?);
    }
    if let Some(selected) = performance {
        // The verified release-approved fastutil lease persists after Preview is dropped.
        leases.push(preserve_bytes(&selected.fastutil, preview::FASTUTIL_SHA, preview::FASTUTIL_LEN)?);
        leases.append(&mut preview_holds);
    } else {
        leases.push(preserve_bytes(&mods_path, &data.managed_mod.sha256, data.managed_mod.bytes as u64)?);
    }
    for native in &data.natives {
        let file = natives.path().join(&native.name);
        leases.push(preserve_bytes(&file, &native.sha256, fs::metadata(&file)?.len())?);
    }
    // Recheck exact managed mods folder immediately before handing a plan over.
    if performance.is_none() {
        ensure!(fs::read_dir(mods_dir)?
            .map(|entry| entry.map(|item| item.path() == mods_path))
            .collect::<io::Result<Vec<_>>>()? == [true], "unmanaged 1.7.10 mods remain disabled");
    } else {
        let actual = fs::read_dir(mods_dir)?.map(|e| e.map(|e| e.file_name())).collect::<io::Result<BTreeSet<_>>>()?;
        let expected = ["gore-client-1710.jar","pylon-0.2.8.jar","gore-pylon-abi-1710.jar","gore-celeritas-1710.jar",crate::performance::VULKAN_NAME]
            .map(OsString::from).into_iter().collect::<BTreeSet<_>>();
        ensure!(actual == expected, "unmanaged 1.7.10 Performance members refused");
    }
    classpath.push(client);
    let mut jvm: Vec<OsString> = data.jvm_args.iter().map(|s| OsString::from(s.as_str())).collect();
    jvm.extend([
        property("-Duser.home=", &home),
        property("-Djava.io.tmpdir=", &tmp),
        property("-Djava.library.path=", natives.path()),
        property("-Dlog4j.configurationFile=", &logging),
        OsString::from("-Dlog4j2.formatMsgNoLookups=true"),
        OsString::from("--add-opens=java.base/java.nio=ALL-UNNAMED"),
    ]);
    // Preserve the validated Power/SDL native-extraction shape without
    // referencing LWJGL2 in Performance or introducing another provider path.
    if performance.is_some() {
        let extraction = under(natives.path(), Path::new("pylon-lwjgl"), true)?;
        leases.push(custody::held_dir(&extraction)?);
        jvm.push(property("-Dorg.lwjgl.system.SharedLibraryExtractPath=", &extraction));
    } else {
        jvm.push(property("-Dorg.lwjgl.librarypath=", natives.path()));
    }
    Ok(Managed1710 {
        game, home, assets, appdata, localappdata, tmp, logs, classpath: env::join_paths(classpath)?,
        jvm, game_arguments: data.game_args, main_class: data.main_class, _runtime_holds: leases, natives,
    })
}

#[cfg(feature = "gore-1710-stage04-private-qa")]
fn hold_1710_qa_cache(files: &[(Artifact, PathBuf)]) -> Result<Vec<File>> {
    files.iter().map(|(a,p)| {
        let mut file = custody::held_file(p).context("Required pinned private 1.7.10 input is not in the warm cache; no download was attempted")?;
        ensure!(a.size.is_some_and(|bytes| bytes > 0) && crate::download::matches(a, &mut file)?,
            "Pinned 1.7.10 cache content or size refused; no download was attempted");
        Ok(file)
    }).collect()
}

#[cfg(feature = "gore-1710-stage04-private-qa")]
const PRIVATE_1710_QA_OPTIONS: &str = concat!(
    "soundCategory_master:0.0\n",
    "enableVsync:false\n",
    "maxFps:260\n",
    "fancyGraphics:true\n",
    "ao:2\n",
    "clouds:true\n",
    "renderDistance:8\n",
    "fullscreen:false\n",
    "pauseOnLostFocus:true\n",
    "snooperEnabled:false\n",
    "advancedOpengl:false\n",
    "mipmapLevels:4\n",
    "particles:0\n",
    "bobView:true\n",
    "gamma:0.0\n",
    "fov:0.0\n",
    "guiScale:2\n",
    "lang:en_US\n",
    "resourcePacks:[]\n",
    "streamSendMetadata:false\n",
    "overrideWidth:1280\n",
    "overrideHeight:720\n",
);

#[cfg(feature = "gore-1710-stage04-private-qa")]
pub(crate) fn prepare_1710_qa_options(game: &Path) -> Result<()> {
    let path = under(game, Path::new("options.txt"), false)?;
    if !custody::present(&path)? {
        let mut out = File::options().write(true).create_new(true).open(&path)?;
        out.write_all(PRIVATE_1710_QA_OPTIONS.as_bytes())?;
        out.sync_all()?;
        return Ok(());
    }
    // Do not replace existing settings. If the game rewrote defaults, every
    // critical value must still be present exactly once before another arm.
    let mut held = custody::held_file(&path)?;
    let length = held.metadata()?.len();
    ensure!(length <= 64 * 1024, "oversized private 1.7.10 options");
    let mut text = String::new();
    (&mut held).take(length + 1).read_to_string(&mut text)?;
    ensure!(text.len() as u64 == length, "private 1.7.10 options length changed");
    let mut actual = BTreeMap::new();
    for line in text.lines() {
        let (key, value) = line.split_once(':').context("unrecognized private 1.7.10 options row")?;
        ensure!(actual.insert(key,value).is_none(), "duplicated private 1.7.10 option");
    }
    for line in PRIVATE_1710_QA_OPTIONS.lines() {
        let (key, value) = line.split_once(':').context("invalid internal QA option")?;
        ensure!(actual.get(key).copied() == Some(value), "private 1.7.10 options differ at {key}; leave user files unchanged");
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn embedded_1_7_10_plan_is_private_and_complete() {
        let plan = validate_embedded_plan().unwrap();
        assert_eq!(plan.asset_count, 674);
        assert_eq!(plan.natives.len(), 9);
        assert_eq!(plan.managed_mod.key, PAYLOAD_MEMBER);
        assert_eq!(plan.client.sum, CLIENT_SHA);
        assert!(!plan.publish_enabled && !plan.updater_enabled);
    }
}

#[cfg(test)]
#[test]
fn gore1710_modded_worlds_are_carried_over_once() -> Result<()> {
    let dir = tempfile::tempdir()?;
    let (old, new) = (dir.path().join("old"), dir.path().join("new"));
    for d in ["old/saves/Mine/region", "old/saves/Both", "old/resourcepacks", "old/config/gore-1710", "new/saves/Both", "new/config/gore-1710"] {
        fs::create_dir_all(dir.path().join(d))?;
    }
    fs::write(old.join("saves/Mine/region/r.0.0.mca"), b"blocks")?;
    fs::write(old.join("saves/Both/level.dat"), b"old")?;
    fs::write(new.join("saves/Both/level.dat"), b"new")?;
    fs::write(old.join("resourcepacks/pack.zip"), b"pack")?;
    fs::write(old.join("config/somemod.cfg"), b"mod")?;
    fs::write(old.join("config/gore-1710/hud.properties"), b"old hud")?;
    fs::write(old.join("options.txt"), b"old options")?;
    fs::write(new.join("options.txt"), b"new options")?;
    fs::write(old.join("servers.dat"), b"servers")?;
    assert_eq!(carry_over(&old, &new)?, 3);
    assert_eq!(fs::read(new.join("saves/Mine/region/r.0.0.mca"))?, b"blocks");
    assert_eq!(fs::read(new.join("saves/Both/level.dat"))?, b"new");
    assert_eq!(fs::read(new.join("resourcepacks/pack.zip"))?, b"pack");
    assert_eq!(fs::read(new.join("config/somemod.cfg"))?, b"mod");
    assert!(!new.join("config/gore-1710/hud.properties").exists());
    assert_eq!(fs::read(new.join("options.txt"))?, b"new options");
    assert!(!new.join("servers.dat").exists());
    assert_eq!(fs::read(old.join("saves/Mine/region/r.0.0.mca"))?, b"blocks");
    assert!(!fs::read_dir(&new)?.any(|e| e.unwrap().file_name().to_string_lossy().starts_with("carry-")));
    // A world the player deletes afterwards does not come back.
    fs::remove_dir_all(new.join("saves/Mine"))?;
    assert_eq!(carry_over(&old, &new)?, 0);
    assert!(!new.join("saves/Mine").exists());
    // Never played with mods: nothing to do, and the folders for it are made when needed.
    let fresh = dir.path().join("fresh");
    fs::create_dir(&fresh)?;
    assert_eq!(carry_over(&dir.path().join("missing"), &fresh)?, 0);
    let first = dir.path().join("first");
    fs::create_dir(&first)?;
    assert_eq!(carry_over(&old, &first)?, 4);
    assert!(!first.join("config/gore-1710").exists() && !first.join("options.txt").exists());
    Ok(())
}

/// The files that `stage_managed_mod` moved out of the way.
#[cfg(test)]
fn set_aside(game: &Path) -> Result<Vec<Vec<u8>>> {
    let mut kept=Vec::new();
    for e in fs::read_dir(game)? {
        let e=e?;
        if e.file_name().to_string_lossy().starts_with("recovered-") {
            for file in fs::read_dir(e.path())? { kept.push(fs::read(file?.path())?); }
        }
    }
    Ok(kept)
}

#[cfg(test)]
#[test]
fn gore1710_earlier_release_is_set_aside() -> Result<()> {
    let plan=validate_embedded_plan()?;
    let dir=tempfile::tempdir()?;
    fs::create_dir(dir.path().join("mods"))?;
    let path=dir.path().join("mods/gore-client-1710.jar");
    let issued=include_bytes!("../../gore-client-1710.jar");
    let earlier=vec![7u8;3_587_130];
    fs::write(&path,&earlier)?;
    stage_managed_mod(&path,issued,&plan.managed_mod)?;
    assert_eq!(hash(&fs::read(&path)?),MOD_SHA);
    assert!(set_aside(dir.path())?==[earlier]);
    Ok(())
}

#[cfg(test)]
#[test]
fn previous_016_managed_upgrade() -> Result<()> {
    let plan = validate_embedded_plan()?;
    let dir = tempfile::tempdir()?;
    fs::create_dir(dir.path().join("mods"))?;
    let path = dir.path().join("mods/gore-client-1710.jar");
    let issued = include_bytes!("../../gore-client-1710.jar");
    let original = fs::read(std::env::var("GORE_PRIOR_1710_QA")?)?;
    assert_eq!(hash(&original),"708f553c3a161cf520d3d355948e885312f15d1433f1cf114c6ed7bec62bd31e");
    fs::write(&path,&original)?;
    stage_managed_mod(&path,issued,&plan.managed_mod)?;
    assert_eq!(hash(&fs::read(&path)?),MOD_SHA);
    stage_managed_mod(&path,issued,&plan.managed_mod)?;
    let mut bad = original;
    bad[18] ^= 1;
    fs::write(&path,&bad)?;
    stage_managed_mod(&path,issued,&plan.managed_mod)?;
    assert_eq!(hash(&fs::read(&path)?),MOD_SHA);
    assert!(set_aside(dir.path())?.contains(&bad));
    Ok(())
}

#[cfg(test)]
#[test]
fn previous_017_managed_upgrade() -> Result<()> {
    let plan = validate_embedded_plan()?;
    let dir = tempfile::tempdir()?;
    fs::create_dir(dir.path().join("mods"))?;
    let path = dir.path().join("mods/gore-client-1710.jar");
    let issued = include_bytes!("../../gore-client-1710.jar");
    let original = fs::read(std::env::var("GORE_PREVIOUS_1710_QA")?)?;
    assert_eq!(hash(&original),"85c458096612a21a98e9c74d994e84112256d78193a8191caee8e44061112535");
    fs::write(&path,&original)?;
    stage_managed_mod(&path,issued,&plan.managed_mod)?;
    assert_eq!(hash(&fs::read(&path)?),MOD_SHA);
    stage_managed_mod(&path,issued,&plan.managed_mod)?;
    let mut bad = original;
    bad[18] ^= 1;
    fs::write(&path,&bad)?;
    stage_managed_mod(&path,issued,&plan.managed_mod)?;
    assert_eq!(hash(&fs::read(&path)?),MOD_SHA);
    assert!(set_aside(dir.path())?.contains(&bad));
    let mut forged = issued.to_vec();
    forged[18] ^= 1;
    fs::write(&path,&forged)?;
    stage_managed_mod(&path,issued,&plan.managed_mod)?;
    assert_eq!(hash(&fs::read(&path)?),MOD_SHA);
    assert!(set_aside(dir.path())?.contains(&forged));
    Ok(())
}
