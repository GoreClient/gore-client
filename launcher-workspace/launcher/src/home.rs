//! Where Gore Client keeps everything: `.goreclient` in the player's user folder.
//! Before 0.1.41 this was `GoreClient-Friends` in Local AppData. The updater moves that folder with one
//! rename while nothing in it is open. It is never copied, merged or deleted: if Windows refuses,
//! the old folder is used this time and the next start tries again.
use anyhow::{Context, Result, ensure};
use std::{
    ffi::{OsString, c_void},
    fs, io,
    os::windows::{ffi::OsStringExt, fs::MetadataExt},
    path::{Path, PathBuf},
    ptr::null_mut,
};
use windows_sys::Win32::{System::Com::CoTaskMemFree, UI::Shell::{FOLDERID_Profile, SHGetKnownFolderPath}};

pub(crate) const HOME: &str = ".goreclient";
pub(crate) const EARLIER: &str = "GoreClient-Friends";
const STORE: &str = "launcher";
const EARLIER_STORE: &str = "updates/gore-bootstrap-v2-vendor-jbr-pylon-no-lighting";

pub(crate) fn user_folder() -> Result<PathBuf> {
    #[cfg(feature = "gore-updater-qa")]
    if let Some(folder) = std::env::var_os("GORE_QA_HOME") { return Ok(PathBuf::from(folder)); }
    let mut text: *mut u16 = null_mut();
    let status = unsafe { SHGetKnownFolderPath(&FOLDERID_Profile, 0, null_mut(), &mut text) };
    let path = if status >= 0 && !text.is_null() {
        let size = (0..32767).find(|&i| unsafe { *text.add(i) == 0 });
        size.map(|size| PathBuf::from(OsString::from_wide(unsafe { std::slice::from_raw_parts(text, size) })))
    } else { None };
    unsafe { CoTaskMemFree(text.cast::<c_void>()) };
    path.filter(|p| p.is_absolute()).context("the user folder was not found")
}

fn folder(path: &Path) -> bool {
    fs::symlink_metadata(path).is_ok_and(|m| m.is_dir() && m.file_attributes() & 0x400 == 0)
}
fn missing(path: &Path) -> bool {
    fs::symlink_metadata(path).is_err_and(|e| e.kind() == io::ErrorKind::NotFound)
}

/// Whether this is the home folder of this Windows user.
pub(crate) fn is_home(data: &Path) -> bool {
    user_folder().is_ok_and(|user| {
        let home = user.join(HOME);
        data == home || matches!((dunce::canonicalize(data), dunce::canonicalize(home)), (Ok(a), Ok(b)) if a == b)
    })
}

/// The folder with the installed releases inside a home folder.
pub(crate) fn store(home: &Path) -> PathBuf {
    let (now, before) = (home.join(STORE), home.join(EARLIER_STORE));
    if missing(&now) && folder(&before) { before } else { now }
}

/// Only a launcher from 0.1.41 on knows the new place, so it has to be the installed one first.
#[allow(dead_code)]
fn ready(earlier: &Path) -> bool {
    let read = || -> Result<bool> {
        let active: serde_json::Value = serde_json::from_slice(&fs::read(earlier.join(EARLIER_STORE).join("active.json"))?)?;
        let version: Vec<u32> = active["version"].as_str().context("version")?.split('.').map(str::parse).collect::<Result<_, _>>()?;
        ensure!(version.len() == 3, "version");
        Ok(version.as_slice() >= [0, 1, 41].as_slice())
    };
    read().unwrap_or(false)
}

/// Picks the folder for this start and moves an earlier one there when that is safe.
#[allow(dead_code)]
pub(crate) fn choose(user: &Path, local: &Path) -> (PathBuf, Option<String>) {
    let (home, earlier) = (user.join(HOME), local.join(EARLIER));
    let mut note = None;
    // `remove_dir` only ever removes an empty folder.
    if folder(&home) && folder(&earlier) { let _ = fs::remove_dir(&home); }
    if missing(&home) && !missing(&earlier) {
        if !ready(&earlier) { return (earlier, None); }
        match fs::rename(&earlier, &home) {
            Ok(()) => note = Some("moved the Gore folder to its new place".to_owned()),
            Err(error) => return (earlier, Some(format!("kept the Gore folder where it is for now: {error}"))),
        }
    }
    // The releases get their short path too. If that has to wait, `store` keeps finding them.
    let before = home.join(EARLIER_STORE);
    if missing(&home.join(STORE)) && folder(&before) && fs::rename(&before, home.join(STORE)).is_ok() {
        let _ = fs::remove_dir(home.join("updates"));
    }
    (home, note)
}

/// An updater from before 0.1.41 still opens the earlier folder. Play from the home folder once there is one.
#[allow(dead_code)]
pub(crate) fn player_data(user: &Path, local: &Path, given: &Path) -> PathBuf {
    let home = user.join(HOME);
    let same = matches!((dunce::canonicalize(given), dunce::canonicalize(local.join(EARLIER))), (Ok(a), Ok(b)) if a == b);
    if same && folder(&home) && (folder(&home.join("instances")) || folder(&home.join("auth"))) { home } else { given.to_owned() }
}

#[cfg(test)]
mod tests {
    use super::*;
    struct Pc { _root: tempfile::TempDir, user: PathBuf, local: PathBuf }
    fn pc() -> Pc {
        let root = tempfile::tempdir().unwrap();
        let (user, local) = (root.path().join("user"), root.path().join("user/AppData/Local"));
        fs::create_dir_all(&local).unwrap();
        Pc { _root: root, user, local }
    }
    fn earlier(pc: &Pc, version: &str) -> PathBuf {
        let old = pc.local.join(EARLIER);
        fs::create_dir_all(old.join("instances/gore/saves/World")).unwrap();
        fs::write(old.join("instances/gore/saves/World/level.dat"), b"mine").unwrap();
        fs::create_dir_all(old.join("auth")).unwrap();
        fs::create_dir_all(old.join(EARLIER_STORE).join("releases").join(version)).unwrap();
        fs::write(old.join(EARLIER_STORE).join("active.json"), format!("{{\"version\":\"{version}\"}}")).unwrap();
        old
    }
    #[test]
    fn home_first_start() {
        let pc = pc();
        assert_eq!(choose(&pc.user, &pc.local).0, pc.user.join(HOME));
        assert!(missing(&pc.local.join(EARLIER)));
    }
    #[test]
    fn home_moves_everything_once() {
        let pc = pc();
        let old = earlier(&pc, "0.1.41");
        let (home, note) = choose(&pc.user, &pc.local);
        assert!(home == pc.user.join(HOME) && note.is_some() && missing(&old));
        assert_eq!(fs::read(home.join("instances/gore/saves/World/level.dat")).unwrap(), b"mine");
        assert!(folder(&home.join("launcher/releases/0.1.41")) && missing(&home.join("updates")));
        assert_eq!(store(&home), home.join("launcher"));
        assert_eq!(choose(&pc.user, &pc.local), (home.clone(), None));
        // An old updater makes a new earlier folder: the player's things stay where they are.
        earlier(&pc, "0.1.41");
        assert_eq!(choose(&pc.user, &pc.local), (home.clone(), None));
        assert_eq!(player_data(&pc.user, &pc.local, &pc.local.join(EARLIER)), home);
    }
    #[test]
    fn home_waits_for_a_launcher_that_knows_it() {
        let pc = pc();
        for version in ["0.1.40", "0.1.9", "x"] {
            let old = earlier(&pc, version);
            assert_eq!(choose(&pc.user, &pc.local).0, old);
            assert!(missing(&pc.user.join(HOME)));
            assert_eq!(player_data(&pc.user, &pc.local, &old), old);
        }
    }
    #[test]
    fn home_waits_while_something_is_open() {
        let pc = pc();
        let old = earlier(&pc, "0.1.41");
        let open = fs::File::open(old.join("instances/gore/saves/World/level.dat")).unwrap();
        let (chosen, note) = choose(&pc.user, &pc.local);
        assert!(chosen == old && note.is_some() && missing(&pc.user.join(HOME)));
        assert_eq!(fs::read(old.join("instances/gore/saves/World/level.dat")).unwrap(), b"mine");
        drop(open);
        assert_eq!(choose(&pc.user, &pc.local).0, pc.user.join(HOME));
    }
    #[test]
    fn home_leaves_an_unrelated_folder_alone() {
        let pc = pc();
        let old = earlier(&pc, "0.1.41");
        fs::create_dir(pc.user.join(HOME)).unwrap();
        assert_eq!(choose(&pc.user, &pc.local).0, pc.user.join(HOME));
        assert!(missing(&old) && folder(&pc.user.join(HOME).join("instances")));
    }
}
