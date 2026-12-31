//! What the player allows Gore Client to send. The launcher asks before the first game and keeps the answer until a
//! game starts. From then on the game's own files count, because the same switches are in Right Shift, Controls.
use anyhow::Result;
use serde::{Deserialize, Serialize};
use std::{fs, io::Read, path::Path, time::SystemTime};

pub(crate) const POLICY: &str = "https://goreclient.com/privacy";
const FILE: &str = "privacy.json";
/// The two game folders, as in `shared_options`.
const GAMES: [&str; 2] = [
    "instances/gore",
    "gore-1710-performance-018-v1/home/Desktop/gore-client-1710/runtime/instances/gore-1710/game",
];
const ONLINE: &str = "config/gore-online.txt";
const COUNT: &str = "config/gore-count.txt";
const SUPPORT: &str = "config/gore-support.txt";

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub(crate) struct Choice {
    /// Capes and badges.
    pub online: bool,
    /// The player count on the website.
    pub count: bool,
    /// Version, PC specs and the last crash, for the staff.
    pub support: bool,
}
#[derive(Clone, Copy, Debug, Serialize, Deserialize)]
struct Saved {
    choice: Choice,
    /// No game has taken this over yet.
    pending: bool,
}

fn saved(data: &Path) -> Option<Saved> {
    serde_json::from_reader(fs::File::open(data.join(FILE)).ok()?.take(4096)).ok()
}
fn keep(path: &Path, bytes: &[u8]) -> Result<()> {
    let folder = path.parent().unwrap_or(path);
    fs::create_dir_all(folder)?;
    let mut file = tempfile::NamedTempFile::new_in(folder)?;
    std::io::Write::write_all(&mut file, bytes)?;
    file.as_file().sync_all()?;
    file.persist(path)?;
    Ok(())
}
fn word(path: &Path) -> Option<String> {
    let mut text = String::new();
    fs::File::open(path).ok()?.take(32).read_to_string(&mut text).ok()?;
    Some(text.trim().to_owned())
}
/// What the version that was changed last says. Nothing written yet means on.
fn newest(data: &Path, name: &str) -> bool {
    GAMES.iter().filter_map(|game| {
        let path = data.join(game).join(name);
        let changed = fs::metadata(&path).and_then(|m| m.modified()).unwrap_or(SystemTime::UNIX_EPOCH);
        Some((changed, word(&path)?))
    }).max_by_key(|(changed, _)| *changed).is_none_or(|(_, word)| !matches!(word.as_str(), "off" | "forget"))
}

/// The player has answered the question once.
pub(crate) fn asked(data: &Path) -> bool {
    saved(data).is_some()
}
pub(crate) fn load(data: &Path) -> Choice {
    match saved(data) {
        Some(s) if s.pending => s.choice,
        _ => Choice { online: newest(data, ONLINE), count: newest(data, COUNT), support: newest(data, SUPPORT) },
    }
}
pub(crate) fn save(data: &Path, choice: Choice) -> Result<()> {
    keep(&data.join(FILE), &serde_json::to_vec_pretty(&Saved { choice, pending: true })?)
}
/// Hands a new answer to the game that is about to start. Runs after the two versions shared their settings, so it wins.
pub(crate) fn before_play(root: &Path, game: &Path) {
    if hand_over(root, game).is_err() {
        eprintln!("event=privacy_choice_unsaved");
    }
}
fn hand_over(root: &Path, game: &Path) -> Result<()> {
    let Some(Saved { choice, pending: true }) = saved(root) else { return Ok(()) };
    let on = |yes: bool| if yes { "on\n" } else { "off\n" };
    keep(&game.join(ONLINE), on(choice.online).as_bytes())?;
    keep(&game.join(COUNT), on(choice.count).as_bytes())?;
    let support = match (choice.support, word(&game.join(SUPPORT)).as_deref()) {
        (true, _) => "on\n",
        // It was on before: the game asks the service to delete what it has.
        (false, Some("on" | "forget")) => "forget\n",
        (false, _) => "off\n",
    };
    keep(&game.join(SUPPORT), support.as_bytes())?;
    keep(&root.join(FILE), &serde_json::to_vec_pretty(&Saved { choice, pending: false })?)
}

#[cfg(test)]
mod tests {
    use super::*;
    const OFF: Choice = Choice { online: false, count: false, support: false };
    const ON: Choice = Choice { online: true, count: true, support: true };

    #[test]
    fn privacy_is_asked_once_and_reaches_the_game() {
        let t = tempfile::tempdir().unwrap();
        let game = t.path().join(GAMES[0]);
        assert!(!asked(t.path()));
        assert_eq!(load(t.path()), ON);
        before_play(t.path(), &game);
        assert!(!game.exists(), "nothing is written before the player answered");
        save(t.path(), OFF).unwrap();
        assert!(asked(t.path()));
        assert_eq!(load(t.path()), OFF);
        before_play(t.path(), &game);
        for name in [ONLINE, COUNT, SUPPORT] {
            assert_eq!(word(&game.join(name)).as_deref(), Some("off"));
        }
        // Changed in the game afterwards: that counts, and the next start leaves it alone.
        fs::write(game.join(COUNT), "on\n").unwrap();
        before_play(t.path(), &game);
        assert_eq!(load(t.path()), Choice { count: true, ..OFF });
    }
    #[test]
    fn privacy_off_deletes_support_info_that_was_on() {
        let t = tempfile::tempdir().unwrap();
        let game = t.path().join(GAMES[1]);
        fs::create_dir_all(game.join("config")).unwrap();
        fs::write(game.join(SUPPORT), "on\n").unwrap();
        save(t.path(), OFF).unwrap();
        before_play(t.path(), &game);
        assert_eq!(word(&game.join(SUPPORT)).as_deref(), Some("forget"));
        assert!(!load(t.path()).support);
        save(t.path(), ON).unwrap();
        before_play(t.path(), &game);
        assert_eq!(word(&game.join(SUPPORT)).as_deref(), Some("on"));
    }
    #[cfg(feature = "gore-future-1710")]
    #[test]
    fn privacy_uses_the_shared_game_folders() {
        assert_eq!(GAMES, crate::shared_options::GAMES);
    }
}
