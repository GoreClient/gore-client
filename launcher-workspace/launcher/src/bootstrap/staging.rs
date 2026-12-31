//! Private cache handling for the disabled-by-default thin Windows bootstrap candidate.
use crate::update::{self, Manifest};
use anyhow::{Context, Result, ensure};
use serde::Deserialize;
use sha2::{Digest, Sha256};
use std::{
    collections::{BTreeMap, BTreeSet},
    ffi::{OsString, c_void},
    fs::{self, File, OpenOptions},
    io::{self, Read, Write},
    os::windows::{ffi::{OsStrExt, OsStringExt}, fs::OpenOptionsExt, io::AsRawHandle},
    path::{Component, Path, PathBuf, Prefix},
    ptr::null_mut,
};
use windows_sys::Win32::{
    Storage::FileSystem::{
        BY_HANDLE_FILE_INFORMATION, FILE_ATTRIBUTE_REPARSE_POINT, FILE_FLAG_BACKUP_SEMANTICS,
        FILE_FLAG_OPEN_REPARSE_POINT, FILE_SHARE_READ, FILE_SHARE_WRITE,
        GetDriveTypeW, GetFileInformationByHandle, MoveFileExW, MOVEFILE_WRITE_THROUGH,
    },
    System::{Com::CoTaskMemFree, WindowsProgramming::DRIVE_FIXED},
    UI::Shell::{FOLDERID_LocalAppData, SHGetKnownFolderPath},
};

/// Which part failed. The updater turns this into the message the player reads.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(super) enum Trouble { AlreadyOpen, InUse, Folder, Blocked, Download }
impl std::fmt::Display for Trouble {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(match self {
            Self::AlreadyOpen => "another updater holds this profile",
            Self::InUse => "files are in use",
            Self::Folder => "the profile folder cannot be used",
            Self::Blocked => "installed files are missing, changed or blocked",
            Self::Download => "the archive did not arrive as signed",
        })
    }
}
impl std::error::Error for Trouble {}

const MAX_RECORD: u64 = 16 * 1024 * 1024;
const MAX_ENTRIES: usize = 20_000;

fn wide_path(path: &Path) -> Vec<u16> {
    path.as_os_str().encode_wide().chain(Some(0)).collect()
}
fn drive_absolute(path: &Path) -> bool {
    let mut parts = path.components();
    matches!(parts.next(), Some(Component::Prefix(p)) if matches!(p.kind(), Prefix::Disk(_) | Prefix::VerbatimDisk(_)))
        && matches!(parts.next(), Some(Component::RootDir))
        && parts.all(|p| matches!(p, Component::Normal(s) if !s.encode_wide().any(|c| c == 0)))
}
pub(super) fn local_app_data() -> Result<PathBuf> {
    #[cfg(feature = "gore-updater-qa")]
    if let Some(folder) = std::env::var_os("GORE_QA_LOCAL") { return Ok(PathBuf::from(folder)); }
    struct CoString(*mut u16);
    impl Drop for CoString {
        fn drop(&mut self) { unsafe { CoTaskMemFree(self.0.cast::<c_void>()) } }
    }
    let mut buffer = CoString(null_mut());
    // Shell owns this allocation. No environment-variable fallback for the install root.
    let status = unsafe { SHGetKnownFolderPath(&FOLDERID_LocalAppData, 0, null_mut(), &mut buffer.0) };
    ensure!(status >= 0 && !buffer.0.is_null(), "Local AppData was not found");
    let size = (0..32767).find(|&i| unsafe { *buffer.0.add(i) == 0 }).context("invalid known-folder path")?;
    let result = PathBuf::from(OsString::from_wide(unsafe { std::slice::from_raw_parts(buffer.0, size) }));
    ensure!(drive_absolute(&result), "Local AppData must be an absolute drive path");
    Ok(result)
}
/// The folder for this start. Only the real profile lives in the home folder.
pub(super) fn data_folder(profile: &crate::pilot::Root) -> Result<(PathBuf, Option<String>)> {
    let local = local_app_data()?;
    if !matches!(profile, crate::pilot::Root::Friends) { return Ok((local.join(profile.name()), None)); }
    Ok(crate::home::choose(&crate::home::user_folder()?, &local))
}
/// The release store this launcher was started from. An updater from before 0.1.41 has its own in the earlier folder.
#[cfg(feature = "gore-future-1710")]
fn running_store(executable: &Path, data: &Path) -> Result<PathBuf> {
    let before = local_app_data()?.join(crate::home::EARLIER).join("updates").join("gore-bootstrap-v2-vendor-jbr-pylon-no-lighting");
    if !crate::home::is_home(data) { return Ok(data.join("updates").join("gore-bootstrap-v2-vendor-jbr-pylon-no-lighting")); }
    let executable = dunce::canonicalize(executable)?;
    Ok(if dunce::canonicalize(&before).is_ok_and(|b| executable.starts_with(b)) { before } else { crate::home::store(data) })
}
pub(super) fn ordinary(handle: &File, directory: bool) -> Result<()> {
    let mut info = BY_HANDLE_FILE_INFORMATION::default();
    // Examine the opened object itself, not a path that might resolve another endpoint.
    if unsafe { GetFileInformationByHandle(handle.as_raw_handle().cast(), &mut info) } == 0 {
        return Err(io::Error::last_os_error().into());
    }
    let meta = handle.metadata()?;
    ensure!(info.dwFileAttributes & FILE_ATTRIBUTE_REPARSE_POINT == 0, "reparse point refused");
    if directory { ensure!(meta.is_dir(), "directory required"); }
    else { ensure!(meta.is_file() && info.nNumberOfLinks == 1, "unshared regular file required"); }
    Ok(())
}
const ACCESS_DENIED: i32 = 5;
const SHARING_VIOLATION: i32 = 32;
const LOCK_VIOLATION: i32 = 33;
/// Antivirus and search indexing hold new files for a moment. Wait for them instead of giving up at once.
fn patient<T>(codes: &[i32], tries: u32, mut work: impl FnMut() -> io::Result<T>) -> io::Result<T> {
    for _ in 1..tries {
        match work() {
            Err(error) if error.raw_os_error().is_some_and(|c| codes.contains(&c)) => {}
            other => return other,
        }
        std::thread::sleep(std::time::Duration::from_millis(250));
    }
    work()
}
fn held_dir(path: &Path) -> Result<File> {
    // Allow normal directory access, but do not share DELETE while an ancestor is held.
    let file = OpenOptions::new().read(true).share_mode(FILE_SHARE_READ | FILE_SHARE_WRITE)
        .custom_flags(FILE_FLAG_OPEN_REPARSE_POINT | FILE_FLAG_BACKUP_SEMANTICS).open(path)?;
    ordinary(&file, true)?;
    Ok(file)
}
fn held_file(path: &Path) -> Result<File> {
    // Deny writes or deletes while hashing, loading, and running the managed GUI.
    let file = patient(&[SHARING_VIOLATION, LOCK_VIOLATION], 8, || OpenOptions::new().read(true).share_mode(FILE_SHARE_READ)
        .custom_flags(FILE_FLAG_OPEN_REPARSE_POINT).open(path))?;
    ordinary(&file, false)?;
    Ok(file)
}
fn hold_chain(path: &Path) -> Result<Vec<File>> {
    ensure!(drive_absolute(path), "path must be on an absolute drive");
    let ancestors: Vec<_> = path.ancestors().collect();
    let drive = ancestors.last().context("missing Windows drive root")?;
    ensure!(unsafe { GetDriveTypeW(wide_path(drive).as_ptr()) } == DRIVE_FIXED,
        "this operation requires a local fixed drive");
    ancestors.into_iter().rev().map(held_dir).collect()
}
fn create_dir(path: &Path) -> Result<File> {
    match fs::create_dir(path) {
        Ok(()) => {}
        Err(error) if error.kind() == io::ErrorKind::AlreadyExists => {}
        Err(error) => return Err(error.into()),
    }
    held_dir(path)
}
fn present(path: &Path) -> Result<bool> {
    match fs::symlink_metadata(path) {
        Ok(_) => Ok(true), // presence is not trust
        Err(error) if error.kind() == io::ErrorKind::NotFound => Ok(false),
        Err(error) => Err(error.into()),
    }
}
fn move_new_slot(source: &Path, target: &Path) -> Result<()> {
    // Same-volume only: no COPY_ALLOWED, no REPLACE_EXISTING.
    let (source, target) = (wide_path(source), wide_path(target));
    patient(&[ACCESS_DENIED, SHARING_VIOLATION, LOCK_VIOLATION], 40, || {
        let moved = unsafe { MoveFileExW(source.as_ptr(), target.as_ptr(), MOVEFILE_WRITE_THROUGH) } != 0;
        if moved { Ok(()) } else { Err(io::Error::last_os_error()) }
    }).context("move a release folder").context(Trouble::InUse)
}

pub(super) struct Cache {
    pub data: PathBuf,
    root: PathBuf,
    releases: PathBuf,
    _directories: Vec<File>,
    _single_writer: File,
}
impl Cache {
    pub fn open(data: &Path) -> Result<Self> { Self::open_data(data.to_owned()) }
    #[cfg(feature = "gore-local-preview")]
    pub fn preview() -> Result<Self> { Self::open_named("GoreClient-Preview") }
    fn open_named(name: &str) -> Result<Self> {
        Self::open_under(&local_app_data().context(Trouble::Folder)?, name)
    }
    fn open_under(local: &Path, name: &str) -> Result<Self> { Self::open_data(local.join(name)) }
    fn open_data(data: PathBuf) -> Result<Self> {
        let mut directories = hold_chain(data.parent().context(Trouble::Folder)?).context(Trouble::Folder)?;
        directories.push(create_dir(&data).context(Trouble::Folder)?);
        let home = crate::home::is_home(&data);
        let updates = data.join("updates");
        if !home { directories.push(create_dir(&updates).context(Trouble::Folder)?); }
        // Preserve the old slot and saves. A vendor-layout supervisor cannot reuse an old manifest.
        let root = updates.join(if cfg!(feature = "gore-friends-vendor-pylon") {
            "gore-bootstrap-v2-vendor-jbr-pylon-no-lighting"
        } else if cfg!(feature = "gore-friends-vendor-jbr") {
            "gore-bootstrap-v1-vendor-jbr"
        } else { "gore-bootstrap-v1" });
        let root = if home { crate::home::store(&data) } else { root };
        directories.push(create_dir(&root).context(Trouble::Folder)?);
        // A launcher that is just closing lets go within a moment.
        let lock = patient(&[SHARING_VIOLATION], 5, || OpenOptions::new().read(true).write(true).create(true).truncate(false)
            .share_mode(0).custom_flags(FILE_FLAG_OPEN_REPARSE_POINT).open(root.join("supervisor.lock")))
            .map_err(|error| {
                let open = error.raw_os_error() == Some(SHARING_VIOLATION);
                anyhow::Error::from(error).context(if open { Trouble::AlreadyOpen } else { Trouble::Folder })
            })?;
        ordinary(&lock, false).context(Trouble::Folder)?;
        let releases = root.join("releases");
        directories.push(create_dir(&releases).context(Trouble::Folder)?);
        Ok(Self { data, root, releases, _directories: directories, _single_writer: lock })
    }
    pub fn last_active(&self) -> Result<Option<Vec<u8>>> {
        let path = self.root.join("active.json");
        if !present(&path)? { return Ok(None); }
        let mut bytes = Vec::new();
        held_file(&path)?.take(update::MAX_MANIFEST + 1).read_to_end(&mut bytes)?;
        ensure!(bytes.len() as u64 <= update::MAX_MANIFEST, "invalid saved feed length");
        Ok(Some(bytes))
    }
    pub fn commit_active(&self, signed_document: &[u8]) -> Result<()> {
        let mut new = tempfile::NamedTempFile::new_in(&self.root)?;
        new.write_all(signed_document)?;
        new.as_file().sync_all()?;
        new.persist(self.root.join("active.json"))?;
        Ok(())
    }
    pub fn existing_slot(&self, manifest: &Manifest, check: &impl Fn() -> Result<()>) -> Result<Option<VerifiedSlot>> {
        let slot = self.releases.join(&manifest.version);
        if !present(&slot)? { return Ok(None); }
        Ok(Some(VerifiedSlot::open(&slot, manifest, check)?))
    }
    /// Set a damaged release aside and rebuild it from its own archive, if that is still exactly the
    /// signed one. `None` means the archive is damaged too and has to be downloaded again.
    pub fn repair(
        &self, manifest: &Manifest, check: &impl Fn() -> Result<()>, emit: impl Fn(&'static str,&'static str),
    ) -> Result<Option<VerifiedSlot>> {
        let slot = self.releases.join(&manifest.version);
        // The launcher deletes every "retired-" folder later on, so a failure here leaves nothing behind for good.
        let aside = (0u32..).map(|n| self.releases.join(format!("retired-{}-{n}", manifest.version)))
            .find(|p| fs::symlink_metadata(p).is_err()).context("unbounded names")?;
        move_new_slot(&slot, &aside)?;
        let intact = |archive: &mut File| -> Result<()> {
            ensure!(archive.metadata()?.len() == manifest.bytes, "saved archive length differs");
            update::copy_signed_archive(&mut *archive, io::sink(), manifest, check)?;
            io::Seek::rewind(archive)?;
            Ok(())
        };
        let saved = held_dir(&aside).and_then(|folder| Ok((folder, held_file(&aside.join("archive.zip"))?)))
            .and_then(|(folder, mut archive)| { intact(&mut archive)?; Ok((folder, archive)) });
        check()?;
        let rebuilt = match saved {
            Ok((folder, archive)) => match self.stage_with_status(manifest, archive, check, emit) {
                Ok(slot) => Some(slot),
                Err(error) => {
                    // Keep the good archive where the next start looks for it.
                    drop(folder);
                    if !present(&slot)? { let _ = move_new_slot(&aside, &slot); }
                    return Err(error);
                }
            },
            Err(_) => None,
        };
        let _ = fs::remove_dir_all(&aside);
        Ok(rebuilt)
    }
    pub fn stage(
        &self, manifest: &Manifest, network_bytes: impl Read, check: &impl Fn() -> Result<()>,
    ) -> Result<VerifiedSlot> {
        self.stage_with_status(manifest,network_bytes,check,|_,_|{})
    }
    pub fn stage_with_status(
        &self, manifest: &Manifest, network_bytes: impl Read, check: &impl Fn() -> Result<()>,
        emit: impl Fn(&'static str,&'static str),
    ) -> Result<VerifiedSlot> {
        let scratch = tempfile::Builder::new().prefix("incoming-").tempdir_in(&self.releases)?;
        let out = scratch.path().join("archive.zip");
        {
            let mut file = OpenOptions::new().write(true).create_new(true).open(&out)?;
            update::copy_signed_archive(network_bytes, &mut file, manifest, check).context(Trouble::Download)?;
            file.sync_all()?;
        }
        check()?;
        let app = scratch.path().join("app");
        fs::create_dir(&app)?;
        {
            let packed = held_file(&out)?;
            emit("Verifying update", "Checking the package contents");
            let inventory = planned_inventory(packed.try_clone()?, manifest)?;
            // Existing Rust extractor, now restricted by the signed, file-only plan above.
            emit("Installing update", "Unpacking files");
            update::extract_release(packed, &app).context(Trouble::Blocked)?;
            check()?;
            emit("Checking files", "Verifying the new installation");
            verify_tree(&app, inventory, check).context(Trouble::Blocked)?;
        }
        let slot = self.releases.join(&manifest.version);
        check()?;
        move_new_slot(scratch.path(), &slot)?;
        let _moved_source = scratch.keep();
        // Reopen and reverify after rename. Never hand the caller a staging pathname.
        VerifiedSlot::open(&slot, manifest, check).context(Trouble::Blocked)
    }
}
pub(super) struct VerifiedSlot {
    pub app: PathBuf,
    _locks: Vec<File>,
}
impl VerifiedSlot {
    fn open(slot: &Path, manifest: &Manifest, check: &impl Fn() -> Result<()>) -> Result<Self> {
        let mut locks = vec![held_dir(slot)?];
        let mut archive = held_file(&slot.join("archive.zip"))?;
        ensure!(archive.metadata()?.len() == manifest.bytes, "saved archive length differs");
        update::copy_signed_archive(&mut archive, io::sink(), manifest, check)?;
        let inventory = planned_inventory(archive.try_clone()?, manifest)?;
        locks.push(archive);
        let app = slot.join("app");
        locks.extend(verify_tree(&app, inventory, check)?);
        Ok(Self { app, _locks: locks })
    }
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct Index {
    format: u32,
    platform: String,
    #[serde(deserialize_with = "unique_records")]
    artifacts: BTreeMap<String, Record>,
}
#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct Record { bytes: u64, sha256: String }
fn unique_records<'de, D: serde::Deserializer<'de>>(d: D) -> std::result::Result<BTreeMap<String, Record>, D::Error> {
    struct Unique;
    impl<'de> serde::de::Visitor<'de> for Unique {
        type Value = BTreeMap<String, Record>;
        fn expecting(&self, formatter: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
            formatter.write_str("an artifact index without duplicate keys")
        }
        fn visit_map<A: serde::de::MapAccess<'de>>(self, mut map: A) -> std::result::Result<Self::Value, A::Error> {
            let mut result = BTreeMap::new();
            while let Some((name, rec)) = map.next_entry()? {
                if result.insert(name, rec).is_some() || result.len() >= MAX_ENTRIES {
                    return Err(serde::de::Error::custom("duplicate or excessive artifact records"));
                }
            }
            Ok(result)
        }
    }
    d.deserialize_map(Unique)
}
pub(super) fn valid_digest(s: &str) -> bool {
    s.len() == 64 && s.bytes().all(|b| b.is_ascii_digit() || (b'a'..=b'f').contains(&b))
}
fn vendor_payload_paths() -> &'static str {
    if cfg!(feature = "gore-friends-vendor-pylon") {
        include_str!("../../vendor-jbr-pylon-payload-paths.txt")
    } else {
        include_str!("../../vendor-jbr-payload-paths.txt")
    }
}
fn valid_name(name: &str) -> bool {
    if cfg!(feature = "gore-friends-vendor-pylon")
        && (name.eq_ignore_ascii_case("performance/modules/starlight-1.0.0+1.8.9.jar")
            || name.eq_ignore_ascii_case("performance/source/starlight-source.zip"))
    { return false; }
    if cfg!(feature = "gore-friends-vendor-pylon")
        && name.eq_ignore_ascii_case("performance/pylon-0.2.8.jar")
    { return false; }
    if cfg!(feature = "gore-friends-vendor-jbr")
        && name.to_ascii_lowercase().starts_with("performance/java25/")
    { return false; }
    // A managed package can never carry the unreviewed module, its source, or
    // the old direct-Play shortcut. The supervised signed entry point is GoreClient.exe.
    if cfg!(any(feature = "gore-bootstrap-friends", feature = "gore-bootstrap-rehearsal", feature = "gore-bootstrap-owner-release"))
        && ["performance/modules/Sarcio-1.2.0-beta.1.jar", "performance/source/sarcio-source.zip",
            "Play Gore Client.cmd"].iter().any(|blocked| name.eq_ignore_ascii_case(blocked))
    {
        return false;
    }
    if name.is_empty() || name.len() > 512 || name.split('/').count() > 20
        || !name.split('/').all(|p| p.len() <= 255 && update::valid_component(p))
        || name.split('/').any(|p| ["1.8.9.jar", "minecraft.jar", "client.jar"].iter().any(|bad| p.eq_ignore_ascii_case(bad)))
    { return false; }
    matches!(name, "manifest.json" | "gore.exe" | "gore-client.jar" | "WebView2Loader.dll"
        | "libunwind.dll" | "LLVM-MinGW-LICENSE.txt" | "Play Gore Client.cmd"
        | "performance/celeritas-gen2.jar" | "performance/fastutil-8.5.15.jar" | "performance/pylon-0.2.8.jar"
        | "performance/NOTICES.txt" | "performance/performance-lock.json" | "performance/performance-modules.json"
        | "performance/java25/release")
        || ["performance/java25/bin/", "performance/java25/conf/",
            "performance/java25/lib/", "performance/java25/legal/"].iter().any(|p| name.starts_with(*p))
        || name.strip_prefix("performance/modules/").is_some_and(|p| !p.contains('/') && p.ends_with(".jar"))
        || name.strip_prefix("performance/licenses/").is_some_and(|p| !p.contains('/') && p.ends_with(".txt"))
        || name.strip_prefix("performance/source/").is_some_and(|p| {
            !p.contains('/') && (p.ends_with(".zip") || p.ends_with(".ps1"))
                || p.strip_prefix("patches/").is_some_and(|p| !p.contains('/') && p.ends_with(".patch"))
        })
}
struct Plan {
    files: BTreeMap<String, Record>,
    dirs: BTreeSet<String>,
}
fn planned_inventory(source: File, manifest: &Manifest) -> Result<Plan> {
    let mut zip = zip::ZipArchive::new(source)?;
    ensure!(zip.len() <= MAX_ENTRIES, "too many archive members");
    let raw = {
        let entry = zip.by_name("manifest.json")?;
        ensure!(entry.is_file() && !entry.is_symlink() && entry.size() <= MAX_RECORD, "invalid inventory entry");
        let mut raw = Vec::new();
        entry.take(MAX_RECORD + 1).read_to_end(&mut raw)?;
        ensure!(raw.len() as u64 <= MAX_RECORD, "inventory too large");
        raw
    };
    let Index { format, platform, artifacts: mut files } = serde_json::from_slice(&raw)?;
    ensure!(format == 1 && platform == manifest.platform, "invalid archived inventory");
    ensure!(files.insert("manifest.json".to_owned(), Record {
        bytes: raw.len() as u64, sha256: format!("{:x}", Sha256::digest(&raw)),
    }).is_none(), "self-listed inventory is not supported");
    ensure!(zip.len() == files.len(), "archive differs from inventory");
    for (name, digest) in [
        ("gore.exe", &manifest.launcher_sha256), ("gore-client.jar", &manifest.client_sha256),
        ("WebView2Loader.dll", &manifest.webview_sha256),
    ] {
        let r = files.get(name).context("missing launcher component")?;
        ensure!(r.sha256.eq_ignore_ascii_case(digest) && r.bytes > 0 && r.bytes <= 64 * 1024 * 1024,
            "core identity differs from feed");
    }
    if cfg!(feature = "gore-friends-vendor-jbr") {
        let expected: BTreeSet<&str> = vendor_payload_paths().lines().collect();
        let required_paths = if cfg!(feature = "gore-friends-vendor-pylon") { 32 } else { 33 };
        let actual: BTreeSet<&str> = files.keys().map(String::as_str).collect();
        ensure!(expected.len() == required_paths && actual == expected, "wrong exact vendor runtime pilot bundle layout");
    } else {
        for name in ["performance/java25/bin/java.exe", "performance/java25/lib/modules", "performance/NOTICES.txt", "libunwind.dll"] {
            ensure!(files.get(name).is_some_and(|r| r.bytes > 0), "mandatory runtime component missing");
        }
        ensure!(files.keys().any(|p| p.starts_with("performance/java25/legal/")), "runtime notices missing");
    }
    let mut dirs = BTreeSet::new();
    let mut folds = BTreeMap::new();
    let mut total = 0u64;
    for (name, record) in &files {
        ensure!(valid_name(name) && valid_digest(&record.sha256), "unsafe inventory record");
        total = total.checked_add(record.bytes).context("expanded count overflow")?;
        ensure!(total <= update::MAX_EXPANDED, "expanded package too large");
        for (depth, _) in name.match_indices('/') {
            let parent = &name[..depth];
            ensure!(!files.contains_key(parent), "file conflicts with directory");
            dirs.insert(parent.to_owned());
        }
    }
    for name in files.keys().chain(dirs.iter()) {
        ensure!(folds.insert(name.to_ascii_lowercase(), name).is_none(), "case collision");
    }
    let mut seen = BTreeSet::new();
    for i in 0..zip.len() {
        let entry = zip.by_index(i)?;
        let name = entry.name();
        ensure!(entry.is_file() && !entry.is_symlink() && entry.name_raw() == name.as_bytes(), "nonregular archive entry");
        ensure!(seen.insert(name.to_owned()) && files.get(name).is_some_and(|r| r.bytes == entry.size()),
            "duplicate, missing or differently sized archive member");
    }
    Ok(Plan { files, dirs })
}
fn verify_tree(dir: &Path, mut plan: Plan, check: &impl Fn() -> Result<()>) -> Result<Vec<File>> {
    let mut pending = vec![String::new()];
    let mut locks = Vec::new();
    while let Some(prefix) = pending.pop() {
        check()?;
        let folder = dir.join(&prefix);
        locks.push(held_dir(&folder)?);
        for child in fs::read_dir(&folder)? {
            let child = child?;
            let leaf = child.file_name().into_string().map_err(|_| anyhow::anyhow!("non-ASCII release path"))?;
            let name = if prefix.is_empty() { leaf } else { format!("{prefix}/{leaf}") };
            if plan.dirs.remove(&name) {
                pending.push(name);
                continue;
            }
            let record = plan.files.remove(&name).context("unexpected release member")?;
            let mut file = held_file(&child.path())?;
            ensure!(file.metadata()?.len() == record.bytes, "installed length differs");
            let mut h = Sha256::new();
            let got = io::copy(&mut (&mut file).take(record.bytes + 1), &mut h)?;
            ensure!(got == record.bytes && format!("{:x}", h.finalize()) == record.sha256, "installed digest differs");
            locks.push(file);
        }
    }
    ensure!(plan.files.is_empty() && plan.dirs.is_empty(), "release tree incomplete");
    Ok(locks)
}

// Deliberately read-only. Report presence, not usernames, player names, paths or file contents.
pub(super) fn preview_legacy(root: &Path) -> Result<String> {
    let mut holds = hold_chain(root)?;
    let instances = root.join("instances");
    if present(&instances)? { holds.push(held_dir(&instances)?); }
    let profile = instances.join("wiped");
    if present(&profile)? { holds.push(held_dir(&profile)?); }
    let config = profile.join("config");
    if present(&config)? { holds.push(held_dir(&config)?); }
    let mut settings = 0;
    for file in [root.join("launcher-settings.json"), profile.join("options.txt"),
        profile.join("wiped-performance.properties"), config.join("wiped-studio.properties"),
        config.join("wiped-hud.properties")] {
        if present(&file)? { holds.push(held_file(&file)?); settings += 1; }
    }
    let mut flags = Vec::new();
    for (label, name) in [("Saves", "saves"), ("Resource packs", "resourcepacks"), ("Separate packs", "wiped-resourcepacks")] {
        let path = profile.join(name);
        let found = present(&path)?;
        if found { holds.push(held_dir(&path)?); }
        flags.push(format!("{label}: {}", if found { "present" } else { "not found" }));
    }
    Ok(format!(
        "Old profile preview only\n\nEligible settings files: {settings}\n{}\n\nNothing was copied. Account data is excluded.\nBack up the old folder before any future opt-in import.",
        flags.join("\n"),
    ))
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn windows_known_folder_and_inert_preview_guards() -> Result<()> {
        let root = local_app_data()?;
        assert!(drive_absolute(&root));
        // Open only directory metadata, do not create %LOCALAPPDATA%\\GoreClient.
        let ancestors = hold_chain(&root)?;
        assert!(!ancestors.is_empty());
        drop(ancestors);
        let scratch = tempfile::tempdir_in(std::env::current_dir()?)?;
        let world = scratch.path().join("instances/wiped/saves");
        fs::create_dir_all(world)?;
        let preferences = scratch.path().join("launcher-settings.json");
        fs::write(&preferences, b"synthetic only")?;
        let summary = preview_legacy(scratch.path())?;
        assert!(summary.contains("Saves: present") && summary.contains("Eligible settings files: 1"));
        assert_eq!(fs::read(&preferences)?, b"synthetic only");
        fs::hard_link(&preferences, scratch.path().join("fixture-hardlink.txt"))?;
        assert!(preview_legacy(scratch.path()).is_err());
        assert!(preview_legacy(Path::new("relative")).is_err());
        Ok(())
    }
    #[test]
    fn package_names_stay_in_the_approved_tree() {
        for path in ["../x", "\\x", "/x", "a//b", "performance/java25/AUX.txt",
            "auth", ".gore", "launcher-settings.json", "performance/modules/1.8.9.jar", "performance/misc/a", "performance/modules/a:stream"] {
            assert!(!valid_name(path), "{path}");
        }
        assert_eq!(valid_name("performance/java25/lib/modules"), !cfg!(feature = "gore-friends-vendor-jbr"));
    }

    #[cfg(feature = "gore-friends-vendor-jbr")]
    #[test]
    fn vendor_app_index_and_path_boundary() {
        let paths: BTreeSet<&str> = vendor_payload_paths().lines().collect();
        let direct_pylon = cfg!(feature = "gore-friends-vendor-pylon");
        assert_eq!(paths.len(), if direct_pylon { 32 } else { 33 });
        if direct_pylon {
            assert!(paths.contains("performance/licenses/SOURCE-AND-REPLACEMENT.txt"));
            assert!(paths.contains("performance/licenses/RELEASE-BUNDLED-NOTICES.txt"));
            assert!(!paths.contains("performance/modules/starlight-1.0.0+1.8.9.jar"));
            assert!(!paths.contains("performance/source/starlight-source.zip"));
            assert!(!valid_name("PERFORMANCE/MODULES/STARLIGHT-1.0.0+1.8.9.JAR"));
            assert!(!valid_name("PERFORMANCE/SOURCE/STARLIGHT-SOURCE.ZIP"));
        }
        assert_eq!(paths.contains("performance/pylon-0.2.8.jar"), !direct_pylon);
        assert_eq!(valid_name("performance/pylon-0.2.8.jar"), !direct_pylon);
        if direct_pylon { assert!(!valid_name("PERFORMANCE/PYLON-0.2.8.JAR")); }
        assert!(paths.contains("performance/source/pylon-0.2.8-source.zip"));
        assert!(paths.contains("manifest.json") && paths.contains("gore.exe"));
        assert!(paths.iter().all(|path| valid_name(path)));
        for path in ["performance/java25/release", "performance/java25/lib/modules",
            "PERFORMANCE/JAVA25/BIN/java.exe", "performance/java25/legal/java.base/LICENSE"] {
            assert!(!valid_name(path));
        }
        assert!(valid_name("performance/source/patches/celeritas-1.8.9-gen2.patch"));
    }
}

// Verify the signed slot containing both game clients.
#[cfg(feature = "gore-future-1710")]
pub(super) struct Verified1710Play {
    pub data: PathBuf,
    _app: VerifiedSlot,
    _directories: Vec<File>,
    _document: File,
}

#[cfg(feature = "gore-future-1710")]
pub(super) fn validate_game_lock(file: &File) -> Result<()> { ordinary(file, false) }

#[cfg(feature = "gore-future-1710")]
pub(super) fn verify_1710_play(executable: &Path, supplied_data: &Path) -> Result<Verified1710Play> {
    let lane = std::hint::black_box(crate::pilot::load())?;
    ensure!(matches!(&lane.profile, crate::pilot::Root::Friends), "1.7.10 requires the reviewed managed scope");
    // The local preview lives in its own profile. Both roots require the same
    // signed receipt, verified archive, exact application tree and held files.
    let local = local_app_data()?;
    let known_data = crate::user_mods::managed_profile(&local, supplied_data);
    let mut ancestors = hold_chain(&known_data)?;
    let data = dunce::canonicalize(&known_data)?;
    ensure!(dunce::canonicalize(supplied_data)? == data, "not the reviewed managed app directory");
    let root = running_store(executable, &data)?;
    ancestors.extend(hold_chain(&root.join("releases"))?);
    // Never trust an environment variable or WebView boolean as a release proof.
    let document = held_file(&root.join("active.json"))?;
    let mut raw = Vec::new();
    document.try_clone()?.take(update::MAX_MANIFEST + 1).read_to_end(&mut raw)?;
    ensure!(raw.len() as u64 <= update::MAX_MANIFEST, "oversized active release");
    let (manifest, remote) = update::verified_manifest(&raw, &lane.url, lane.pin)?;
    let version = env!("CARGO_PKG_VERSION");
    ensure!(manifest.version == version && update::numeric_version(version)? >= update::numeric_version(lane.minimum)?
        && remote.as_str() == manifest.download
        && remote.path() == format!("{}/{version}/gore-client-windows-x86_64.zip", lane.archives)
        && remote.query().is_none() && remote.fragment().is_none(),
        "the signed 1.7.10-capable active release is not ready");
    let slot = VerifiedSlot::open(&root.join("releases").join(version), &manifest, &|| Ok(()))?;
    ensure!(dunce::canonicalize(executable)? == dunce::canonicalize(slot.app.join("gore.exe"))?,
        "Play originated outside the held managed slot");
    Ok(Verified1710Play { data, _app: slot, _directories: ancestors, _document: document })
}

#[cfg(test)]
#[test]
fn receive_signed_gore_current() -> Result<()> {
    let lane = crate::pilot::load()?;
    let raw = fs::read(std::env::var("GORE_FEED_QA")?)?;
    let (manifest,remote) = update::verified_manifest(&raw, &lane.url, lane.pin)?;
    let expected = env!("CARGO_PKG_VERSION");
    assert_eq!(manifest.version, expected);
    assert!(update::numeric_version(&manifest.version)? > update::numeric_version("0.1.12")?);
    assert_eq!(remote.as_str(),manifest.download);
    assert_eq!(remote.path(),format!("{}/{expected}/gore-client-windows-x86_64.zip",lane.archives));
    assert!(remote.query().is_none() && remote.fragment().is_none());
    let temp = tempfile::tempdir_in(std::env::current_dir()?)?;
    let root = temp.path().to_owned();
    let releases = root.join("releases");
    let _directories = vec![held_dir(&root)?,create_dir(&releases)?];
    let _single_writer = File::create(root.join("local.lock"))?;
    let cache = Cache{data:root.clone(),root,releases,_directories,_single_writer};
    let ok = || Ok(());
    let slot = cache.stage(&manifest,File::open(std::env::var("GORE_ZIP_QA")?)?,&ok)?;
    assert_eq!(fs::read(slot.app.join("performance/performance-lock.json"))?,include_bytes!("../../performance-lock.json"));
    let digests: BTreeMap<String,String> = serde_json::from_slice(include_bytes!("../../performance-lock.json"))?;
    let renderer = fs::read(slot.app.join("performance/celeritas-gen2.jar"))?;
    assert_eq!(format!("{:x}",Sha256::digest(&renderer)),digests["celeritas-gen2.jar"]);
    drop(slot);
    cache.commit_active(&raw)?;
    assert_eq!(cache.last_active()?.unwrap(),raw);
    assert!(cache.existing_slot(&manifest,&ok)?.is_some());
    println!("Actual compatible staging: owner signature, exact 32 paths, installed hashes, renderer lock, scratch pointer and re-open passed");
    Ok(())
}

#[cfg(all(feature="gore-bootstrap-owner-release",feature="gore-future-1710"))]
pub(super) fn read_for_recheck(data:&Path, profile:&crate::pilot::Root)->Result<Vec<u8>> {
    ensure!(matches!(profile, crate::pilot::Root::Friends), "wrong managed profile");
    let expected = crate::user_mods::managed_profile(&local_app_data()?, data);
    let _profile=hold_chain(&expected)?;
    ensure!(dunce::canonicalize(data)? == dunce::canonicalize(&expected)?, "wrong managed profile");
    let root=running_store(&std::env::current_exe()?, &expected)?;
    let _parents=hold_chain(&root)?;
    let mut raw=Vec::new();
    held_file(&root.join("active.json"))?.take(update::MAX_MANIFEST+1).read_to_end(&mut raw)?;
    ensure!(raw.len() as u64 <= update::MAX_MANIFEST,"oversized active document");
    Ok(raw)
}

/// Play from the home folder with the real signed package, in a scratch user folder.
#[cfg(all(test, feature = "gore-updater-qa", feature = "gore-future-1710"))]
#[test]
fn home_play_finds_the_signed_release() -> Result<()> {
    let home = crate::home::user_folder()?.join(crate::home::HOME);
    let exe = home.join("launcher/releases").join(env!("CARGO_PKG_VERSION")).join("app/gore.exe");
    assert_eq!(crate::user_mods::managed_profile(&local_app_data()?, &home), home);
    let active = verify_1710_play(&exe, &home)?;
    assert_eq!(active.data, dunce::canonicalize(&home)?);
    drop(active);
    // A copy outside the signed release is still refused.
    let stray = home.join("gore.exe");
    fs::copy(&exe, &stray)?;
    assert!(verify_1710_play(&stray, &home).is_err());
    fs::remove_file(&stray)?;
    Ok(())
}

