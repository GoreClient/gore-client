//! Remove superseded copies after an update has started successfully. The supervisor only ever
//! opens the release named by active.json or a newer signed one, so older slots are never read again.
//! Best effort: anything unexpected, in use or unrecognised is left alone until the next start.
use crate::update::numeric_version;
use anyhow::{Context, Result, ensure};
use sha2::{Digest, Sha256};
use std::{
    fs::{self, OpenOptions},
    os::windows::fs::OpenOptionsExt,
    path::{Path, PathBuf},
    time::Duration,
};

#[allow(dead_code)]
mod custody { include!("vendor_jbr_windows.inc.rs"); }

const PROFILE: &str = "GoreClient-Friends";
const V1: &str = "gore-bootstrap-v1-vendor-jbr-pylon-no-lighting";
const V2: &str = "gore-bootstrap-v2-vendor-jbr-pylon-no-lighting";
/// Updaters this project has retired: exact length and SHA-256.
const RETIRED: [(u64, &str); 4] = [
    (3_063_808, "a002e04e55f8985a019819cc69036e5fbfc55e0b0903ebae3aa1809a1c0acf78"),
    (3_063_808, "a2aded625c1214ad551add6efb5a7811ed40e00db903338fb8253c2fde209b94"),
    (2_809_344, "c0ddf531a4fe6bceeae5402e7cc5686a6c85a5b8cc5ccefffe757e3b7247affe"),
    (3_180_544, "bc1e6cccb0cbab428ea8b2d347862dd2795288c15b4ef67e648a43c8633743f5"),
];

pub(crate) fn start(executable: &Path, data: &Path) {
    let (executable, data) = (executable.to_owned(), data.to_owned());
    let _ = std::thread::Builder::new().name("gore-release-cleanup".into()).spawn(move || {
        // The supervisor replaces active.json just after this window is allowed to show.
        // Do not open that file while the replacement can still be happening.
        for _ in 0..2 {
            std::thread::sleep(Duration::from_secs(45));
            match clean(&executable, &data, env!("CARGO_PKG_VERSION")) {
                Ok(count) => { eprintln!("event=release_cleanup removed={count}"); return; }
                Err(error) => eprintln!("event=release_cleanup_skipped reason={error:#}"),
            }
        }
    });
}

fn clean(executable: &Path, data: &Path, version: &str) -> Result<usize> {
    let data = dunce::canonicalize(data)?;
    ensure!(data.file_name().is_some_and(|n| n == PROFILE || n == crate::home::HOME), "not the public profile");
    let slot = dunce::canonicalize(executable)?.parent().and_then(Path::parent).context("release slot")?.to_owned();
    let releases = slot.parent().context("releases folder")?.to_owned();
    let store = releases.parent().context("update store")?.to_owned();
    ensure!(slot.file_name().is_some_and(|n| n == version) && releases.file_name().is_some_and(|n| n == "releases")
        && (store.parent() == Some(data.join("updates").as_path()) || crate::home::is_home(&data) && store == data.join("launcher")), "not running from an installed release");
    let _held = custody::hold_chain(&releases)?;
    let active: serde_json::Value = serde_json::from_slice(&fs::read(store.join("active.json"))?)?;
    ensure!(active["version"] == version, "this release is not active yet");
    let own = store.file_name().and_then(|n| n.to_str()).context("store name")?;
    ensure!(own == V1 || own == V2 || own == "launcher", "unknown update store");
    let mut removed = sweep(&releases, version)?;
    if own != V1 {
        // The renamed updater never returns to the first store. Skip it if an old updater is open.
        let old = data.join("updates").join(V1);
        if custody::present(&old.join("releases"))? {
            let _held = custody::hold_chain(&old.join("releases"))?;
            let lock = OpenOptions::new().read(true).write(true).create(true).truncate(false)
                .share_mode(0).open(old.join("supervisor.lock"));
            if let Ok(_lock) = lock { removed += sweep(&old.join("releases"), version)?; }
        }
    }
    Ok(removed)
}

/// Only plain directories named as an older version, or this project's own temporary names.
fn superseded(name: &str, version: &str) -> bool {
    if name.starts_with("incoming-") || name.starts_with("retired-") { return true; }
    match (numeric_version(name), numeric_version(version)) {
        (Ok(found), Ok(current)) => found < current
            && name == format!("{}.{}.{}", found[0], found[1], found[2]),
        _ => false,
    }
}

fn sweep(releases: &Path, version: &str) -> Result<usize> {
    let mut removed = 0;
    for entry in fs::read_dir(releases)? {
        let entry = entry?;
        let name = entry.file_name();
        let Some(name) = name.to_str().filter(|n| superseded(n, version)) else { continue };
        let path = entry.path();
        // Links and junctions are refused. Release the handle, which would block removal.
        if custody::held_dir(&path).map(drop).is_err() { continue; }
        // Windows refuses to rename a folder with any open file inside, so a release still used
        // by a running game stays whole instead of being half deleted.
        let doomed = if name.starts_with("retired-") { path } else {
            let target = free_name(releases, name);
            if custody::move_new_slot(&path, &target).is_err() { continue; }
            target
        };
        if fs::remove_dir_all(&doomed).is_ok() { removed += 1; }
    }
    Ok(removed)
}
fn free_name(releases: &Path, name: &str) -> PathBuf {
    (0u32..).map(|n| releases.join(format!("retired-{name}-{n}")))
        .find(|p| fs::symlink_metadata(p).is_err()).expect("unbounded names")
}

/// Remove the recovery copy beside GoreClient.exe once the current updater has started us.
pub(crate) fn retired_updaters(folder: &Path) -> usize {
    RETIRED.iter().filter(|(bytes, digest)| {
        let path = folder.join(format!("GoreClient.old-{digest}.exe"));
        let known = custody::held_file(&path).is_ok_and(|file| file.metadata().is_ok_and(|m| m.len() == *bytes))
            && fs::read(&path).is_ok_and(|b| format!("{:x}", Sha256::digest(&b)) == *digest);
        known && fs::remove_file(&path).is_ok()
    }).count()
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fs::File;

    struct Fixture { _root: tempfile::TempDir, data: PathBuf }
    impl Fixture {
        fn new(profile: &str) -> Self {
            let root = tempfile::tempdir_in(std::env::current_dir().unwrap()).unwrap();
            let data = dunce::canonicalize(root.path()).unwrap().join(profile);
            fs::create_dir_all(data.join("instances/gore/saves/World")).unwrap();
            fs::write(data.join("instances/gore/saves/World/level.dat"), b"world").unwrap();
            fs::create_dir_all(data.join("auth")).unwrap();
            fs::write(data.join("auth/keep"), b"keep").unwrap();
            Self { _root: root, data }
        }
        fn releases(&self, store: &str) -> PathBuf { self.data.join("updates").join(store).join("releases") }
        fn slot(&self, store: &str, version: &str) -> PathBuf {
            let slot = self.releases(store).join(version);
            fs::create_dir_all(slot.join("app/performance/source")).unwrap();
            for f in ["archive.zip", "app/gore.exe", "app/performance/source/a.zip"] { fs::write(slot.join(f), version).unwrap(); }
            slot
        }
        fn active(&self, store: &str, version: &str) {
            fs::write(self.data.join("updates").join(store).join("active.json"), format!("{{\"version\":\"{version}\"}}")).unwrap();
        }
        fn clean(&self, store: &str, version: &str) -> Result<usize> {
            clean(&self.releases(store).join(version).join("app/gore.exe"), &self.data, version)
        }
        fn left(&self, store: &str) -> Vec<String> {
            let mut names: Vec<_> = fs::read_dir(self.releases(store)).unwrap().map(|e| e.unwrap().file_name().into_string().unwrap()).collect();
            names.sort(); names
        }
        fn player_files_intact(&self) {
            assert_eq!(fs::read(self.data.join("instances/gore/saves/World/level.dat")).unwrap(), b"world");
            assert_eq!(fs::read(self.data.join("auth/keep")).unwrap(), b"keep");
        }
    }

    #[test]
    fn removes_older_releases_from_both_stores() {
        let f = Fixture::new(PROFILE);
        for v in ["0.1.9", "0.1.15", "0.1.16", "0.1.17"] { f.slot(V2, v); }
        for v in ["0.1.3", "0.1.13", "0.1.14"] { f.slot(V1, v); }
        for n in ["incoming-Ab12", "retired-0.1.2-0"] { f.slot(V2, n); }
        for n in ["my-backup", "0.1.015", "0.1"] { f.slot(V2, n); }
        fs::write(f.releases(V2).join("0.1.4"), b"a file, not a release").unwrap();
        f.active(V2, "0.1.16"); f.active(V1, "0.1.14");
        assert_eq!(f.clean(V2, "0.1.16").unwrap(), 7);
        assert_eq!(f.left(V2), ["0.1", "0.1.015", "0.1.16", "0.1.17", "0.1.4", "my-backup"]);
        assert!(f.left(V1).is_empty());
        assert!(f.releases(V2).join("0.1.16/app/performance/source/a.zip").is_file());
        assert_eq!(f.clean(V2, "0.1.16").unwrap(), 0);
        f.player_files_intact();
    }
    #[test]
    fn waits_until_the_new_release_is_active() {
        let f = Fixture::new(PROFILE);
        f.slot(V2, "0.1.15"); f.slot(V2, "0.1.16"); f.active(V2, "0.1.15");
        assert!(f.clean(V2, "0.1.16").is_err());
        assert_eq!(f.left(V2), ["0.1.15", "0.1.16"]);
    }
    #[test]
    fn a_release_in_use_stays_whole() {
        let f = Fixture::new(PROFILE);
        let busy = f.slot(V2, "0.1.15"); f.slot(V2, "0.1.16"); f.active(V2, "0.1.16");
        let open = File::open(busy.join("app/performance/source/a.zip")).unwrap();
        assert_eq!(f.clean(V2, "0.1.16").unwrap(), 0);
        for file in ["archive.zip", "app/gore.exe", "app/performance/source/a.zip"] { assert!(busy.join(file).is_file()); }
        drop(open);
        assert_eq!(f.clean(V2, "0.1.16").unwrap(), 1);
        assert_eq!(f.left(V2), ["0.1.16"]);
    }
    #[test]
    fn an_open_old_updater_keeps_its_store() {
        let f = Fixture::new(PROFILE);
        f.slot(V1, "0.1.14"); f.slot(V2, "0.1.16"); f.active(V2, "0.1.16");
        let lock = OpenOptions::new().read(true).write(true).create(true).truncate(false).share_mode(0)
            .open(f.data.join("updates").join(V1).join("supervisor.lock")).unwrap();
        assert_eq!(f.clean(V2, "0.1.16").unwrap(), 0);
        assert_eq!(f.left(V1), ["0.1.14"]);
        drop(lock);
        assert_eq!(f.clean(V2, "0.1.16").unwrap(), 1);
    }
    #[test]
    fn the_first_store_only_cleans_itself() {
        let f = Fixture::new(PROFILE);
        f.slot(V1, "0.1.14"); f.slot(V1, "0.1.16"); f.slot(V2, "0.1.15"); f.active(V1, "0.1.16");
        assert_eq!(f.clean(V1, "0.1.16").unwrap(), 1);
        assert_eq!((f.left(V1), f.left(V2)), (vec!["0.1.16".to_owned()], vec!["0.1.15".to_owned()]));
    }
    #[test]
    fn other_profiles_and_portable_copies_are_untouched() {
        for name in ["GoreClient-Preview", "GoreClient-Preview.QA-Retained-1"] {
            let f = Fixture::new(name);
            f.slot(V2, "0.1.15"); f.slot(V2, "0.1.16"); f.active(V2, "0.1.16");
            assert!(f.clean(V2, "0.1.16").is_err());
            assert_eq!(f.left(V2), ["0.1.15", "0.1.16"]);
        }
        let f = Fixture::new(PROFILE);
        f.slot(V2, "0.1.15"); f.active(V2, "0.1.16");
        let loose = f.data.join("app/gore.exe");
        fs::create_dir_all(loose.parent().unwrap()).unwrap(); fs::write(&loose, b"x").unwrap();
        assert!(clean(&loose, &f.data, "0.1.16").is_err());
        assert_eq!(f.left(V2), ["0.1.15"]);
    }
    #[test]
    fn a_junction_is_not_followed() {
        let f = Fixture::new(PROFILE);
        f.slot(V2, "0.1.16"); f.active(V2, "0.1.16");
        // mklink reads a forward slash as a switch.
        let outside = f.data.join("instances").join("gore").join("saves");
        let link = f.releases(V2).join("0.1.15");
        let made = std::process::Command::new("cmd").args(["/c", "mklink", "/J"]).arg(&link).arg(&outside).output().unwrap();
        assert!(made.status.success());
        assert_eq!(f.clean(V2, "0.1.16").unwrap(), 0);
        f.player_files_intact();
        fs::remove_dir(&link).unwrap();
    }
    #[test]
    fn only_the_exact_retired_updater_is_deleted() {
        let root = tempfile::tempdir_in(std::env::current_dir().unwrap()).unwrap();
        let named = root.path().join(format!("GoreClient.old-{}.exe", RETIRED[1].1));
        fs::write(&named, b"someone else's file").unwrap();
        assert_eq!(retired_updaters(root.path()), 0);
        assert!(named.is_file());
        let real = fs::read(std::env::var_os("GORE_RENAME_QA_OLD_OUTER").expect("fixture")).unwrap();
        fs::write(&named, &real).unwrap();
        let current = root.path().join("GoreClient.exe"); fs::write(&current, &real).unwrap();
        assert_eq!(retired_updaters(root.path()), 1);
        assert!(!named.exists() && current.is_file());
    }
}
