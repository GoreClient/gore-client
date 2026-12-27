//! Vendor-provisioned stock Java (Eclipse Temurin) for the configured friends payload only.
use anyhow::{Context, Result, bail, ensure};
use reqwest::{StatusCode, Url, blocking::{Client, Response}, header, redirect::Policy};
use serde::Deserialize;
use sha2::{Digest, Sha256};
use std::{
    collections::{BTreeMap, BTreeSet}, fs::{self, File, OpenOptions}, io::{self, Read, Seek, SeekFrom, Write},
    os::windows::fs::OpenOptionsExt, path::{Path, PathBuf}, time::Duration,
};
use windows_sys::Win32::Storage::FileSystem::FILE_FLAG_OPEN_REPARSE_POINT;

mod custody {
    include!("vendor_jbr_windows.inc.rs");
}

const ORIGIN: &str = "https://github.com/adoptium/temurin25-binaries/releases/download/jdk-25.0.5.1%2B2/OpenJDK25U-jre_x64_windows_hotspot_25.0.5.1_2.zip";
const CDN_HOST: &str = "release-assets.githubusercontent.com";
const CDN_PATH: &str = "/github-production-release-asset/901810329/fcf083a0-cdc3-4aa2-8011-3e4b7a385825";
const ARCHIVE_ROOT: &str = "jdk-25.0.5.1+2-jre/";
const ARCHIVE_BYTES: u64 = 58_599_439;
// The SHA-256 Eclipse Adoptium publishes next to this archive.
const ARCHIVE_HASH: &str = "3260a1b9899f30ac80d737daafc053042c525249f52d066101fbf81d78d73f25";
const SLOT: &str = "temurin-25.0.5.1+2-jre-winx64-3260a1b9899f30ac";
const INVENTORY: &str = include_str!("../vendor-java-inventory.json");
const FILE_COUNT: usize = 320;

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct Record {
    bytes: u64,
    sha256: String,
}
#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct Plan {
    files: BTreeMap<String, Record>,
    // Archive members that are recognised but not installed. The JRE archive has none.
    vendor_headers: BTreeSet<String>,
}

fn plan() -> Result<Plan> {
    let plan: Plan = serde_json::from_str(INVENTORY)?;
    ensure!(plan.files.len() == FILE_COUNT && plan.vendor_headers.is_empty(),
        "embedded vendor runtime inventory count mismatch");
    let mut casefolded = BTreeMap::<String, String>::new();
    for name in plan.files.keys().chain(&plan.vendor_headers) {
        ensure!(name.split('/').all(crate::update::valid_component), "invalid embedded vendor runtime name");
        ensure!(!(plan.files.contains_key(name) && plan.vendor_headers.contains(name)), "overlapping embedded vendor inventory");
        for prefix in name.match_indices('/').map(|(i, _)| &name[..i]).chain(std::iter::once(name.as_str())) {
            if let Some(old) = casefolded.insert(prefix.to_ascii_lowercase(), prefix.to_owned()) {
                ensure!(old == prefix, "embedded runtime path collision");
            }
        }
    }
    for name in ["bin/java.exe", "bin/server/jvm.dll", "lib/modules", "release", "legal/java.base/LICENSE"] {
        ensure!(plan.files.contains_key(name), "embedded runtime inventory incomplete");
    }
    Ok(plan)
}

fn redirect_target(location: &str) -> Result<Url> {
    // GitHub generates short-lived query tokens. Pin everything else to the
    // specific asset observed on the release. Do not log the URL.
    ensure!(location.len() <= 8192 && location.starts_with("https://"), "invalid Temurin publisher redirect");
    let url = Url::parse(location).map_err(|_| anyhow::anyhow!("invalid Temurin publisher redirect"))?;
    ensure!(
        url.scheme() == "https" && url.host_str() == Some(CDN_HOST)
            && url.username().is_empty() && url.password().is_none() && url.port().is_none()
            && url.path() == CDN_PATH && url.fragment().is_none()
            && url.query().is_some_and(|query| !query.is_empty()),
        "Temurin publisher redirect did not select the approved asset"
    );
    Ok(url)
}

fn response() -> Result<Response> {
    let client = Client::builder().https_only(true).no_proxy().redirect(Policy::none())
        .connect_timeout(Duration::from_secs(10)).timeout(Duration::from_secs(180)).build()?;
    let get = |url: Url| -> Result<Response> {
        let found = client.get(url.clone()).header(header::ACCEPT_ENCODING, "identity").send()
            .map_err(reqwest::Error::without_url)?;
        ensure!(found.url() == &url, "unexpected vendor response endpoint");
        Ok(found)
    };
    let first = get(Url::parse(ORIGIN)?)?;
    let found = match first.status() {
        StatusCode::OK => first,
        StatusCode::FOUND => {
            let location = first.headers().get(header::LOCATION)
                .and_then(|value| value.to_str().ok()).context("Temurin publisher redirect has no valid target")?;
            let target = redirect_target(location)?;
            drop(first);
            get(target)?
        }
        _ => bail!("Eclipse Adoptium did not return the pinned Java release"),
    };
    ensure!(found.status() == StatusCode::OK && found.content_length() == Some(ARCHIVE_BYTES),
        "incorrect official Temurin runtime response length or status");
    ensure!(found.headers().get(header::CONTENT_ENCODING).is_none_or(|v| v.as_bytes() == b"identity"),
        "unexpected encoding for the pinned official archive");
    Ok(found)
}

fn begin_download(path: &Path) -> Result<()> {
    eprintln!("event=vendor_java_download bytes={ARCHIVE_BYTES}");
    let found = response()?;
    let mut file = OpenOptions::new().write(true).create_new(true).share_mode(0)
        .custom_flags(FILE_FLAG_OPEN_REPARSE_POINT).open(path)?;
    let n = io::copy(&mut found.take(ARCHIVE_BYTES + 1), &mut file)?;
    ensure!(n == ARCHIVE_BYTES, "truncated or oversized vendor runtime");
    file.sync_all()?;
    Ok(())
}

fn open_verified_archive(path: &Path) -> Result<zip::ZipArchive<File>> {
    let mut file = custody::held_file(path)?;
    ensure!(file.metadata()?.len() == ARCHIVE_BYTES, "incorrect vendor runtime archive length");
    let mut hash = Sha256::new();
    ensure!(io::copy(&mut (&mut file).take(ARCHIVE_BYTES + 1), &mut hash)? == ARCHIVE_BYTES
        && format!("{:x}", hash.finalize()) == ARCHIVE_HASH, "official Temurin runtime SHA-256 verification failed");
    file.seek(SeekFrom::Start(0))?;
    Ok(zip::ZipArchive::new(file)?)
}

fn wanted_dirs<'a>(names: impl Iterator<Item = &'a String>) -> BTreeSet<String> {
    names.flat_map(|name| name.match_indices('/').map(|(i, _)| name[..i].to_owned())).collect()
}

fn check_archive<R: Read + Seek>(zip: &mut zip::ZipArchive<R>, plan: &Plan) -> Result<()> {
    let want_dirs = wanted_dirs(plan.files.keys().chain(&plan.vendor_headers));
    let mut files = BTreeSet::new();
    let mut dirs = BTreeSet::new();
    ensure!(zip.len() <= plan.files.len() + plan.vendor_headers.len() + want_dirs.len() + 1,
        "too many official vendor archive entries");
    for i in 0..zip.len() {
        let entry = zip.by_index(i)?;
        let name = entry.name();
        ensure!(!entry.is_symlink() && entry.name_raw() == name.as_bytes(), "unexpected vendor archive member type");
        let name = name.strip_prefix(ARCHIVE_ROOT).context("unexpected vendor archive root")?;
        if entry.is_dir() {
            let name = name.strip_suffix('/').unwrap_or(name); // vendor root itself has an empty suffix
            ensure!((name.is_empty() || want_dirs.contains(name)) && dirs.insert(name.to_owned()),
                "unknown or duplicate vendor archive directory");
        } else {
            ensure!(entry.is_file() && files.insert(name.to_owned()), "unknown or duplicate vendor archive file");
            if let Some(record) = plan.files.get(name) {
                ensure!(entry.size() == record.bytes, "unexpected selected vendor member length");
            } else {
                ensure!(plan.vendor_headers.contains(name), "unapproved file in official runtime archive");
            }
        }
    }
    ensure!(files.len() == plan.files.len() + plan.vendor_headers.len(), "incomplete official vendor runtime archive");
    Ok(())
}

fn verify_file(file: &mut File, record: &Record) -> Result<()> {
    ensure!(file.metadata()?.len() == record.bytes, "cached vendor member length differs");
    let mut hash = Sha256::new();
    ensure!(io::copy(&mut (&mut *file).take(record.bytes + 1), &mut hash)? == record.bytes
        && format!("{:x}", hash.finalize()) == record.sha256, "cached vendor member digest differs");
    Ok(())
}

fn verify_tree(root: &Path, plan: &Plan) -> Result<Vec<File>> {
    let mut dirs = wanted_dirs(plan.files.keys());
    let mut files: BTreeSet<&str> = plan.files.keys().map(String::as_str).collect();
    let mut todo = vec![String::new()];
    let mut holds = Vec::new();
    while let Some(prefix) = todo.pop() {
        let current = root.join(&prefix);
        holds.push(custody::held_dir(&current)?);
        for entry in fs::read_dir(&current)? {
            let entry = entry?;
            let leaf = entry.file_name().into_string().map_err(|_| anyhow::anyhow!("non-ASCII vendor cache name"))?;
            let path = if prefix.is_empty() { leaf } else { format!("{prefix}/{leaf}") };
            if dirs.remove(&path) { todo.push(path); continue; }
            ensure!(files.remove(path.as_str()), "unexpected installed vendor member");
            let mut held = custody::held_file(&entry.path())?;
            verify_file(&mut held, &plan.files[&path]).with_context(|| format!("check vendor runtime {path}"))?;
            holds.push(held);
        }
    }
    ensure!(files.is_empty() && dirs.is_empty(), "incomplete cached vendor runtime");
    Ok(holds)
}

fn populate(temp: &Path, runtime: &Path, plan: &Plan, fill: impl FnOnce(&Path) -> Result<()>) -> Result<()> {
    let temp_hold = custody::held_dir(temp)?;
    let archive = temp.join("vendor.zip");
    fill(&archive)?;
    let mut zip = open_verified_archive(&archive)?;
    check_archive(&mut zip, plan)?;
    let mut holds = vec![custody::create_dir(runtime)?];
    for dir in wanted_dirs(plan.files.keys()) { holds.push(custody::create_dir(&runtime.join(dir))?); }
    for (name, record) in &plan.files {
        let mut entry = zip.by_name(&format!("{ARCHIVE_ROOT}{name}"))?;
        let destination = runtime.join(name);
        let mut out = OpenOptions::new().write(true).create_new(true).share_mode(0)
            .custom_flags(FILE_FLAG_OPEN_REPARSE_POINT).open(&destination)?;
        ensure!(io::copy(&mut (&mut entry).take(record.bytes + 1), &mut out)? == record.bytes,
            "selected vendor archive member length differs");
        out.flush()?;
        out.sync_all()?;
    }
    // Hash the actually written output files while handles deny writes/replaces, then reopen after rename.
    let verified = verify_tree(runtime, plan)?;
    drop(verified);
    drop(holds);
    drop(temp_hold);
    Ok(())
}

/// Keep trusted directory and read-only file handles until the Minecraft process is finished.
pub(crate) struct Runtime {
    root: PathBuf,
    _holds: Vec<File>,
}
impl Runtime {
    pub(crate) fn java(&self) -> PathBuf { self.root.join("bin/java.exe") }
}

pub(crate) fn acquire(data: &Path) -> Result<Runtime> {
    let known = crate::user_mods::managed_profile(&custody::local_app_data()?, data);
    let holds = custody::hold_chain(&known).context("verify the managed local application folder")?;
    ensure!(dunce::canonicalize(&known)? == data, "vendor Java requires a managed Gore profile");
    acquire_from(&known, holds, begin_download)
}

/// Command-line tools (install, demo, benchmark, trial) may use any data folder. Its ancestors are
/// held and every file is verified exactly like the managed profile. Player launches use `acquire`.
pub(crate) fn acquire_local(data: &Path) -> Result<Runtime> {
    acquire_from(data, custody::hold_chain(data).context("verify the local data folder")?, begin_download)
}

#[cfg(feature = "gore-1710-stage04-private-qa")]
pub(crate) fn acquire_1710_qa_cached(data: &Path) -> Result<Runtime> {
    let known = crate::user_mods::managed_profile(&custody::local_app_data()?, data);
    let holds = custody::hold_chain(&known).context("verify the managed local application folder")?;
    ensure!(dunce::canonicalize(&known)? == data, "private 1.7.10 runtime requires a managed Gore profile");
    ensure!(custody::present(&known.join("runtime-vendor-v1").join(SLOT))?, "private 1.7.10 cache is not prewarmed; no download was attempted");
    acquire_from(&known, holds, |_| anyhow::bail!("private 1.7.10 QA never provisions runtime files from the network"))
}

fn acquire_from(known: &Path, mut holds: Vec<File>, fill: impl FnOnce(&Path) -> Result<()>) -> Result<Runtime> {
    let store = known.join("runtime-vendor-v1");
    holds.push(custody::create_dir(&store)?);
    let lock = OpenOptions::new().read(true).write(true).create(true).truncate(false).share_mode(0)
        .custom_flags(FILE_FLAG_OPEN_REPARSE_POINT).open(store.join("vendor.lock"))?;
    custody::ordinary(&lock, false)?;
    holds.push(lock);
    let root = store.join(SLOT);
    let plan = plan()?;
    if !custody::present(&root)? {
        let scratch = tempfile::Builder::new().prefix("incoming-java-").tempdir_in(&store)?;
        let temp_ancestor = custody::held_dir(scratch.path())?;
        let temp = scratch.path().join("runtime");
        populate(scratch.path(), &temp, &plan, fill)?;
        custody::move_new_slot(&temp, &root)?;
        drop(temp_ancestor);
    }
    // Whether cold or warm, authenticate the actual tree every time. Do not replace corrupt/off-owner files.
    holds.extend(verify_tree(&root, &plan).context("vendor runtime cache did not verify; Play stopped without changing the existing slot")?);
    Ok(Runtime { root, _holds: holds })
}

#[cfg(test)]
pub(crate) fn acquire_fixture(data: &Path, fill: impl FnOnce(&Path) -> Result<()>) -> Result<Runtime> {
    acquire_from(data, custody::hold_chain(data)?, fill)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn vendor_exact_existing_archive_members() -> Result<()> {
        // Optional targeted fixture uses the previously downloaded vendor archive read-only.
        let Some(path) = std::env::var_os("GORE_QA_VENDOR_ZIP") else { return Ok(()); };
        let archive = PathBuf::from(path);
        let mut zip = open_verified_archive(&archive)?;
        let selected = plan()?;
        check_archive(&mut zip, &selected)?;
        for (name, expected) in &selected.files {
            let mut entry = zip.by_name(&format!("{ARCHIVE_ROOT}{name}"))?;
            let mut hash = Sha256::new();
            let got = io::copy(&mut (&mut entry).take(expected.bytes + 1), &mut hash)?;
            ensure!(got == expected.bytes && format!("{:x}", hash.finalize()) == expected.sha256,
                "official runtime fixture digest differs: {name}");
        }
        Ok(())
    }
    #[test]
    fn vendor_exact_redirect_only() {
        let good = format!("https://{CDN_HOST}{CDN_PATH}?token=synthetic-fixture");
        assert_eq!(redirect_target(&good).unwrap().path(), CDN_PATH);
        for other in [
            good.replace("https://", "http://"),
            good.replace(CDN_HOST, "another.example.invalid"),
            good.replace(CDN_HOST, &format!("{CDN_HOST}.attacker.invalid")),
            good.replace(CDN_PATH, "/github-production-release-asset/901810329/other"),
            format!("https://{CDN_HOST}:444{CDN_PATH}?token=fixture"),
            format!("https://not-owner@{CDN_HOST}{CDN_PATH}?token=fixture"),
            format!("https://{CDN_HOST}{CDN_PATH}"),
            format!("{good}#fragment"),
            format!("{CDN_PATH}?token=fixture"),
            format!("https://{CDN_HOST}{CDN_PATH}?{}", "a".repeat(8192)),
        ] {
            assert!(redirect_target(&other).is_err());
        }
    }
    #[test]
    fn vendor_pin_is_temurin_25_in_its_own_slot() {
        assert!(ORIGIN.starts_with("https://github.com/adoptium/temurin25-binaries/releases/download/"));
        assert!(ORIGIN.contains("-jre_x64_windows_hotspot_") && ORIGIN.ends_with(".zip"));
        // Existing installs hold JetBrains files in a "jbr-" slot; never reuse or overwrite it.
        assert!(SLOT.starts_with("temurin-25.") && SLOT.ends_with(&ARCHIVE_HASH[..16]));
        assert!(SLOT.split('/').count() == 1 && crate::update::valid_component(SLOT));
        let plan = plan().unwrap();
        assert!(plan.vendor_headers.is_empty() && !plan.files.keys().any(|name| name.starts_with("include/")));
        assert!(plan.files.contains_key("NOTICE") && plan.files.contains_key("bin/jfr.exe"));
        assert!(!INVENTORY.to_ascii_lowercase().contains("jetbrains"));
    }
    #[test]
    fn vendor_wrong_archive_is_refused() -> Result<()> {
        let dir = tempfile::tempdir()?;
        let path = dir.path().join("vendor.zip");
        fs::write(&path, b"short")?;
        assert!(open_verified_archive(&path).is_err());
        File::create(&path)?.set_len(ARCHIVE_BYTES)?;
        assert!(open_verified_archive(&path).is_err());
        Ok(())
    }
    #[test]
    fn vendor_live_download_from_publisher() -> Result<()> {
        // Optional: fetches the real archive over the pinned route. Needs network.
        if std::env::var_os("GORE_QA_VENDOR_LIVE").is_none() { return Ok(()); }
        let dir = tempfile::tempdir()?;
        let path = dir.path().join("vendor.zip");
        begin_download(&path)?;
        let mut zip = open_verified_archive(&path)?;
        check_archive(&mut zip, &plan()?)
    }
}
