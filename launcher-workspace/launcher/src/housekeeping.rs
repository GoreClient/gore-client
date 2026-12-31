//! Removes what earlier games left behind: staging folders after a hard shutdown, and old logs.
//! Call only while holding launcher.lock, which proves that no other game uses these folders.
//! Best effort: only exact names this launcher makes, never a link, and a failure changes nothing.
use std::{
    collections::BTreeMap,
    fs,
    os::windows::fs::MetadataExt,
    path::{Path, PathBuf},
    time::SystemTime,
};

const PROFILES: [&str; 2] = [crate::home::EARLIER, crate::home::HOME];
const KEEP_LOGS: usize = 20;

pub(crate) fn start(data: &Path) {
    if data.file_name().is_none_or(|n| !PROFILES.iter().any(|p| n == *p)) { return; }
    // List before this game makes its own folders, then delete without delaying the start.
    let found = leftovers(data);
    if found.is_empty() { return; }
    let _ = std::thread::Builder::new().name("gore-housekeeping".into()).spawn(move || {
        let removed = found.iter().filter(|(path, folder)| {
            if *folder { fs::remove_dir_all(path) } else { fs::remove_file(path) }.is_ok()
        }).count();
        eprintln!("event=housekeeping removed={removed}");
    });
}

/// The six letters or digits that tempfile adds, and what follows them.
fn made_here<'a>(name: &'a str, prefix: &str) -> Option<&'a str> {
    let rest = name.strip_prefix(prefix)?;
    (rest.len() >= 6 && rest.as_bytes()[..6].iter().all(u8::is_ascii_alphanumeric)).then(|| &rest[6..])
}

fn entries(folder: &Path) -> Vec<(String, fs::Metadata, PathBuf)> {
    let ordinary = fs::symlink_metadata(folder).is_ok_and(|m| m.is_dir() && m.file_attributes() & 0x400 == 0);
    if !ordinary { return Vec::new(); }
    fs::read_dir(folder).into_iter().flatten().flatten().filter_map(|e| {
        let meta = fs::symlink_metadata(e.path()).ok()?;
        (meta.file_attributes() & 0x400 == 0).then_some((e.file_name().into_string().ok()?, meta, e.path()))
    }).collect()
}

fn leftovers(data: &Path) -> Vec<(PathBuf, bool)> {
    let mut found = Vec::new();
    for (folder, prefixes) in [
        (data.to_owned(), &["natives-", "play-mods-"][..]),
        (data.join("gore-1710-layout-v1/native-runs"), &["win64-"][..]),
        (data.join("gore-1710-performance-018-v1/native-runs"), &["win64-"][..]),
    ] {
        for (name, meta, path) in entries(&folder) {
            if meta.is_dir() && prefixes.iter().any(|p| made_here(&name, p) == Some("")) { found.push((path, true)); }
        }
    }
    for folder in ["launcher-logs", "instances/gore/launcher-logs",
        "gore-1710-layout-v1/home/Desktop/gore-client-1710/runtime/instances/gore-1710/game/launcher-logs",
        "gore-1710-performance-018-v1/home/Desktop/gore-client-1710/runtime/instances/gore-1710/game/launcher-logs"] {
        for prefix in ["play-", "game-", "game-1710-"] {
            let mut games: BTreeMap<String, (SystemTime, Vec<PathBuf>)> = BTreeMap::new();
            for (name, meta, path) in entries(&data.join(folder)) {
                let Some(end) = made_here(&name, prefix) else { continue };
                if !meta.is_file() || ![".log", "-gc.log", "-memory.csv", ".jfr", ".jfc"].contains(&end) { continue; }
                let time = meta.modified().unwrap_or(SystemTime::UNIX_EPOCH);
                let game = games.entry(name[..prefix.len() + 6].to_owned()).or_insert((time, Vec::new()));
                game.0 = game.0.max(time);
                game.1.push(path);
            }
            let mut games: Vec<_> = games.into_values().collect();
            games.sort_by_key(|g| std::cmp::Reverse(g.0));
            found.extend(games.into_iter().skip(KEEP_LOGS).flat_map(|g| g.1).map(|p| (p, false)));
        }
    }
    found
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::Duration;

    #[test]
    fn housekeeping_keeps_recent_logs_and_everything_unknown() {
        let t = tempfile::tempdir().unwrap();
        let data = t.path();
        for folder in ["natives-a1B2c3/x", "natives-mine", "play-mods-abc123", "natives-abc1234", "instances/gore/saves",
            "gore-1710-performance-018-v1/native-runs/win64-abcdef", "launcher-logs"] {
            fs::create_dir_all(data.join(folder)).unwrap();
        }
        let logs = data.join("launcher-logs");
        for i in 0..30u64 {
            for end in [".log", "-gc.log"] {
                let f = fs::File::create(logs.join(format!("play-aaaa{i:02}{end}"))).unwrap();
                f.set_modified(SystemTime::UNIX_EPOCH + Duration::from_secs(1000 + i)).unwrap();
            }
        }
        fs::write(logs.join("notes.log"), "mine").unwrap();
        fs::write(logs.join("play-aaaa00.txt"), "mine").unwrap();
        let found: Vec<String> = leftovers(data).into_iter()
            .map(|(p, _)| p.file_name().unwrap().to_string_lossy().into_owned()).collect();
        assert_eq!(found.len(), 3 + 20);
        for expected in ["natives-a1B2c3", "play-mods-abc123", "win64-abcdef", "play-aaaa00.log", "play-aaaa09-gc.log"] {
            assert!(found.iter().any(|n| n == expected), "{expected}");
        }
        for kept in ["natives-mine", "natives-abc1234", "notes.log", "play-aaaa00.txt", "play-aaaa10.log"] {
            assert!(!found.iter().any(|n| n == kept), "{kept}");
        }
    }
}
