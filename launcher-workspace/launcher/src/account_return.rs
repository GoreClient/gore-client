//! One-use, launch-scoped UI notification. Game code cannot select, add,
//! remove or start an account. A request is a zero-length file, never a command,
//! path to execute, log message or a persistent account preference.
use std::{fs, io, path::{Path, PathBuf}, process::Command};

const ENV: &str = "GORE_RETURN_TO_ACCOUNTS";

pub(super) struct Ticket {
    root: PathBuf,
}

fn plain(path: &Path, directory: bool) -> bool {
    let Ok(m) = fs::symlink_metadata(path) else { return false; };
    #[cfg(windows)]
    {
        use std::os::windows::fs::MetadataExt;
        if m.file_attributes() & 0x400 != 0 { return false; } // reparse points
    }
    if directory { m.is_dir() } else { m.is_file() && m.len() == 0 }
}

impl Ticket {
    fn create(logs: &Path) -> io::Result<Self> {
        if !plain(logs, true) {
            return Err(io::Error::other("unavailable launcher directory"));
        }
        let logs = dunce::canonicalize(logs)?;
        let root = tempfile::Builder::new().prefix("gore-menu-").rand_bytes(24)
            .tempdir_in(logs)?.keep();
        let ticket = Self { root };
        fs::File::create_new(ticket.root.join("armed"))?;
        Ok(ticket)
    }

    pub(super) fn offer(cmd: &mut Command, logs: &Path, stay_open: bool) -> Option<Self> {
        // Never use an inherited parent-process preference, trial or stale ticket.
        cmd.env_remove(ENV);
        if !stay_open { return None; }
        let ticket = Self::create(logs).ok()?;
        cmd.env(ENV, &ticket.root);
        Some(ticket)
    }

    pub(super) fn requested(&self, started: bool, clean_exit: bool) -> bool {
        started && clean_exit && plain(&self.root, true)
            && plain(&self.root.join("armed"), false)
            && plain(&self.root.join("open-accounts"), false)
    }
}

impl Drop for Ticket {
    fn drop(&mut self) {
        // Never recursively delete data offered by a game or an unrelated mod.
        if !plain(&self.root, true) { return; }
        for name in ["armed", "open-accounts"] {
            let file = self.root.join(name);
            if plain(&file, false) { let _ = fs::remove_file(file); }
        }
        let _ = fs::remove_dir(&self.root);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn account_return_only_after_own_clean_play() {
        let base = tempfile::tempdir().unwrap();
        let logs = base.path().join("launcher-logs");
        fs::create_dir(&logs).unwrap();
        let mut cmd = Command::new("never-run");
        let active = Ticket::offer(&mut cmd, &logs, true).unwrap();
        assert_eq!(active.root.file_name().unwrap().to_str().unwrap().len(), "gore-menu-".len() + 24);
        assert!(cmd.get_envs().any(|(key, val)| key == ENV && val == Some(active.root.as_os_str())));
        let next = Ticket::offer(&mut cmd, &logs, true).unwrap();
        assert_ne!(active.root, next.root);
        assert!(!active.requested(true, true));
        let cue = active.root.join("open-accounts");
        fs::File::create_new(&cue).unwrap();
        assert!(active.requested(true, true));
        assert!(!active.requested(false, true));
        assert!(!active.requested(true, false));
        assert!(!next.requested(true, true));
        let former = active.root.clone();
        drop(active);
        assert!(!former.exists());
        assert!(Ticket::offer(&mut cmd, &logs, false).is_none());
        assert!(!cmd.get_envs().any(|(k,v)| k == ENV && v.is_some()));
        let invalid_dir = logs.join("missing");
        assert!(Ticket::offer(&mut cmd, &invalid_dir, true).is_none());
        assert!(!cmd.get_envs().any(|(k,v)| k == ENV && v.is_some()));
    }

    #[test]
    fn account_return_never_interprets_a_payload_or_cleans_unknown_files() {
        let logs = tempfile::tempdir().unwrap();
        let t = Ticket::create(logs.path()).unwrap();
        let marker = t.root.join("open-accounts");
        fs::write(&marker, b"ignore me").unwrap();
        assert!(!t.requested(true, true));
        drop(t);
        assert_eq!(fs::read(marker).unwrap(), b"ignore me");
        let t = Ticket::create(logs.path()).unwrap();
        fs::create_dir(t.root.join("open-accounts")).unwrap();
        assert!(!t.requested(true, true));
    }
}
