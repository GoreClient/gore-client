//! A short history of starts beside the player's profile, so a failed one can be looked at later.
//! No account data, and the Windows user name is taken out of paths.
use std::{
    fs::{File, OpenOptions},
    io::Write,
    os::windows::fs::OpenOptionsExt,
    path::PathBuf,
    sync::Mutex,
};
use windows_sys::Win32::Storage::FileSystem::{FILE_FLAG_OPEN_REPARSE_POINT, FILE_SHARE_READ, FILE_SHARE_WRITE};

pub(super) const SHOWN: &str = "%LOCALAPPDATA%\\GoreClient-Friends\\updater-log.txt";
const LIMIT: u64 = 64 * 1024;
struct Log { file: File, hide: Vec<(String, &'static str)> }
static LOG: Mutex<Option<Log>> = Mutex::new(None);

/// Best effort: a start never fails because its log could not be written.
pub(super) fn begin(profile: &str) {
    let Ok(local) = crate::staging::local_app_data() else { return };
    let folder = local.join(profile);
    if std::fs::create_dir_all(&folder).is_err() { return; }
    let path = folder.join("updater-log.txt");
    let open = |fresh: bool| OpenOptions::new().append(!fresh).write(true).truncate(fresh).create(true)
        .share_mode(FILE_SHARE_READ | FILE_SHARE_WRITE).custom_flags(FILE_FLAG_OPEN_REPARSE_POINT).open(&path);
    // Look before clearing: never empty a file that is not our own ordinary log.
    let Ok(file) = open(false) else { return };
    if crate::staging::ordinary(&file, false).is_err() { return; }
    let file = if file.metadata().is_ok_and(|m| m.len() > LIMIT) {
        drop(file);
        match open(true) { Ok(file) => file, Err(_) => return }
    } else { file };
    let mut hide = vec![(local.to_string_lossy().into_owned(), "%LOCALAPPDATA%")];
    if let Some(home) = std::env::var_os("USERPROFILE").map(PathBuf::from).filter(|p| p.is_absolute()) {
        hide.push((home.to_string_lossy().into_owned(), "%USERPROFILE%"));
    }
    if let Ok(mut log) = LOG.lock() { *log = Some(Log { file, hide }); }
}
pub(super) fn ready() -> bool { LOG.lock().is_ok_and(|l| l.is_some()) }

pub(super) fn note(text: &str) {
    let Ok(mut log) = LOG.lock() else { return };
    let Some(log) = log.as_mut() else { return };
    let line = line(text, &log.hide);
    let _ = log.file.write_all(line.as_bytes());
}
fn line(text: &str, hide: &[(String, &str)]) -> String {
    let mut text: String = text.chars().map(|c| if c.is_control() { ' ' } else { c }).take(1200).collect();
    for (path, short) in hide {
        for form in [path.replace('\\', "\\\\"), path.replace('\\', "/"), path.clone()] {
            if !form.is_empty() { text = text.replace(&form, short); }
        }
    }
    let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_secs() as i64);
    let now = chrono::DateTime::from_timestamp(now, 0).map(|t| t.format("%Y-%m-%d %H:%M:%S").to_string()).unwrap_or_default();
    format!("{now} UTC  {text}\r\n")
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn the_user_name_is_taken_out_and_a_note_is_one_line() {
        let hide = [(r"C:\Users\Someone\AppData\Local".to_owned(), "%LOCALAPPDATA%"), (r"C:\Users\Someone".to_owned(), "%USERPROFILE%")];
        let got = line("could not open C:\\Users\\Someone\\AppData\\Local\\GoreClient-Friends\nand \"C:\\\\Users\\\\Someone\\\\Desktop\" C:/Users/Someone/x", &hide);
        assert!(!got.contains("Someone") && got.contains(r"%LOCALAPPDATA%\GoreClient-Friends"), "{got}");
        assert_eq!(got.matches('\n').count(), 1);
        assert!(got.ends_with("\r\n") && got.starts_with("20"));
    }
}
