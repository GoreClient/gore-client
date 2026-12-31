//! What the player reads when Gore Client cannot start, and the line that goes into the log.
use crate::staging::Trouble;

/// The launcher started, but closed or stayed silent before its window was ready.
#[derive(Debug)]
pub(super) enum Launcher {
    Quit(String),
    Silent,
}
impl std::fmt::Display for Launcher {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            Self::Quit(detail) => write!(f, "launcher closed early: {detail}"),
            Self::Silent => f.write_str("launcher did not answer in time"),
        }
    }
}
impl std::error::Error for Launcher {}

/// The update server answered with something else than the file.
#[derive(Debug)]
pub(super) struct Answer(pub u16);
impl std::fmt::Display for Answer {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result { write!(f, "server answered {}", self.0) }
}
impl std::error::Error for Answer {}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(super) enum Reason {
    AlreadyOpen, InUse, DiskFull, Blocked, SmartAppControl, Folder, Clock, Intercepted, Offline, Server, Download, Window, Slow, Unknown,
}

impl Reason {
    pub(super) fn network(self) -> bool {
        matches!(self, Self::Clock | Self::Intercepted | Self::Offline | Self::Server | Self::Download)
    }
}

// Windows error numbers. The text next to them is translated, the number is not.
const DISK_FULL: [i32; 2] = [39, 112];
const VIRUS: [i32; 2] = [225, 226];
const POLICY: [i32; 1] = [1260];
const SMART_APP_CONTROL: i32 = 4551;

/// Only explicit Windows security errors block the fallback. Ordinary damaged
/// files can have Trouble::Blocked context too, so check the original OS code.
pub(super) fn stop_install(error: &anyhow::Error) -> bool {
    error.chain().filter_map(|e| e.downcast_ref::<std::io::Error>()?.raw_os_error())
        .any(|code| VIRUS.contains(&code) || POLICY.contains(&code) || code == SMART_APP_CONTROL)
}

#[test]
fn package_policy_refusal_is_terminal() {
    for code in [225, 226, 1260, 4551] {
        let error = anyhow::Error::from(std::io::Error::from_raw_os_error(code)).context("verifying installation");
        assert!(stop_install(&error));
    }
    assert!(!stop_install(&anyhow::anyhow!("incorrect length")));
}
const CERT_EXPIRED: [&str; 2] = ["-2146762495", "-2146893016"];
const CERT_UNTRUSTED: [&str; 2] = ["-2146762487", "-2146893019"];

pub(super) fn of(error: &anyhow::Error) -> Reason {
    let codes: Vec<i32> = error.chain().filter_map(|e| e.downcast_ref::<std::io::Error>()?.raw_os_error()).collect();
    let has = |list: &[i32]| codes.iter().any(|c| list.contains(c));
    if has(&DISK_FULL) { return Reason::DiskFull; }
    if has(&[SMART_APP_CONTROL]) { return Reason::SmartAppControl; }
    if has(&VIRUS) || has(&POLICY) { return Reason::Blocked; }
    if let Some(launcher) = error.downcast_ref::<Launcher>() {
        return match launcher {
            Launcher::Silent => Reason::Slow,
            Launcher::Quit(detail) => quit(detail),
        };
    }
    if error.downcast_ref::<Answer>().is_some() { return Reason::Server; }
    if error.chain().any(|e| e.is::<reqwest::Error>()) {
        let text = format!("{error:#}");
        if CERT_EXPIRED.iter().any(|c| text.contains(c)) { return Reason::Clock; }
        if CERT_UNTRUSTED.iter().any(|c| text.contains(c)) { return Reason::Intercepted; }
        return Reason::Offline;
    }
    match error.downcast_ref::<Trouble>() {
        Some(Trouble::AlreadyOpen) => Reason::AlreadyOpen,
        Some(Trouble::InUse) => Reason::InUse,
        Some(Trouble::Folder) => Reason::Folder,
        Some(Trouble::Blocked) => Reason::Blocked,
        Some(Trouble::Download) => Reason::Download,
        None => Reason::Unknown,
    }
}

/// The launcher sends its reason as text, so the error numbers in it are read as text too.
fn quit(detail: &str) -> Reason {
    let number = |list: &[i32]| list.iter().any(|n| detail.contains(&format!("(os error {n})")));
    if detail.contains("Close the game") || number(&[32, 33]) { Reason::InUse }
    else if number(&DISK_FULL) { Reason::DiskFull }
    else if detail.contains("bundle is incomplete") || number(&VIRUS) { Reason::Blocked }
    else if number(&[5]) { Reason::Folder }
    // Its window could not be made, or it crashed without a word: both are nearly always the graphics driver.
    else if detail.starts_with("Native launcher") || detail.starts_with("exit code") { Reason::Window }
    else { Reason::Unknown }
}

pub(super) fn message(reason: Reason) -> &'static str {
    match reason {
        Reason::AlreadyOpen => "Gore Client is already open.\n\nLook for it on the taskbar. If you can’t find it, end GoreClient.exe and gore.exe in Task Manager and open it again.",
        Reason::InUse => "Another program is still using Gore Client’s files.\n\nClose the game if it’s running, wait a minute and try again. An antivirus scan can cause this too.",
        Reason::DiskFull => "There isn’t enough free space on your Windows drive.\n\nFree up about 1 GB and try again.",
        Reason::Blocked => "Windows or your antivirus blocked or removed a Gore Client file.\n\nOpen Windows Security, then Protection history, and look for gore.exe. If you use another antivirus, check its history.",
        Reason::SmartAppControl => "Smart App Control in Windows blocked Gore Client.\n\nIt blocks apps that aren’t code-signed, and Gore Client isn’t signed yet.",
        Reason::Folder => "Gore Client can’t use its folder:\n%USERPROFILE%\\.goreclient\n\nCheck that the folder isn’t read-only and wasn’t moved to another drive.",
        Reason::Clock => "Your PC’s date or time looks wrong, so the secure connection was refused.\n\nTurn on “Set time automatically” in Windows Settings and try again.",
        Reason::Intercepted => "Something is getting in the way of the secure connection to our update server.\n\nThis is usually an antivirus that scans web traffic, a VPN, or a school or work network.",
        Reason::Offline => "Gore Client couldn’t reach its update server.\n\nCheck your internet connection. If you use a VPN, or a school or work network, try without it.",
        Reason::Server => "Our update server didn’t send the file.\n\nThis is probably on our side. Try again in a few minutes.",
        Reason::Download => "The download was cut off or damaged on the way.\n\nTry again. If it keeps happening, try another network.",
        Reason::Window => "The launcher closed before its window could open.\n\nUpdating your graphics driver usually fixes this.",
        Reason::Slow => "The launcher took too long to start.\n\nYour PC may be busy, or an antivirus is still checking the new files. Wait a minute and try again.",
        Reason::Unknown => "Gore Client couldn’t start.\n\nRestart your PC and try again.",
    }
}

/// The whole text of the message box.
pub(super) fn text(reason: Reason, log: bool) -> String {
    let mut text = message(reason).to_owned();
    if log && reason != Reason::AlreadyOpen {
        text.push_str("\n\nStill stuck? Send us this file on Discord:\n");
        text.push_str(crate::log::SHOWN);
    }
    text
}

#[cfg(test)]
mod tests {
    use super::*;
    use anyhow::{Context, anyhow};
    use std::io::Error as Io;
    fn io(code: i32) -> anyhow::Error { Io::from_raw_os_error(code).into() }
    #[test]
    fn every_failure_has_its_own_reason() {
        let cases = [
            (io(32).context(Trouble::AlreadyOpen), Reason::AlreadyOpen),
            (io(5).context(Trouble::InUse), Reason::InUse),
            (io(112).context(Trouble::Download), Reason::DiskFull),
            (io(225).context("start"), Reason::Blocked),
            (io(4551).context("start"), Reason::SmartAppControl),
            (io(5).context(Trouble::Folder), Reason::Folder),
            (anyhow!("installed digest differs").context(Trouble::Blocked), Reason::Blocked),
            (anyhow!("length").context(Trouble::Download), Reason::Download),
            (Answer(503).into(), Reason::Server),
            (Launcher::Silent.into(), Reason::Slow),
            (Launcher::Quit("exit code 1".into()).into(), Reason::Window),
            (Launcher::Quit("Close the game before upgrading your Gore profile.".into()).into(), Reason::InUse),
            (Launcher::Quit("open settings: in use (os error 32)".into()).into(), Reason::InUse),
            (Launcher::Quit("save: full (os error 112)".into()).into(), Reason::DiskFull),
            (Launcher::Quit("Gore Client bundle is incomplete".into()).into(), Reason::Blocked),
            (Launcher::Quit("make folder: denied (os error 5)".into()).into(), Reason::Folder),
            (Launcher::Quit("Native launcher: no OpenGL".into()).into(), Reason::Window),
            (Launcher::Quit("exit code 0xc0000005".into()).into(), Reason::Window),
            (Launcher::Quit("something else".into()).into(), Reason::Unknown),
            (anyhow!("something new"), Reason::Unknown),
        ];
        for (error, reason) in cases { assert_eq!(of(&error), reason, "{error:#}"); }
        let more: anyhow::Result<()> = Err(io(5)).context(Trouble::Folder).context("outer words");
        assert_eq!(of(&more.unwrap_err()), Reason::Folder);
    }
    #[test]
    fn messages_say_what_to_do() {
        use Reason::*;
        let all = [AlreadyOpen, InUse, DiskFull, Blocked, SmartAppControl, Folder, Clock, Intercepted, Offline, Server, Download, Window, Slow, Unknown];
        let distinct: std::collections::BTreeSet<_> = all.iter().map(|r| message(*r)).collect();
        assert_eq!(distinct.len(), all.len());
        for r in all {
            assert!(message(r).contains("\n\n") && message(r).len() < 330, "{r:?}");
            assert!(!message(r).to_lowercase().contains("turn off"), "{r:?}");
            assert_eq!(text(r, true).contains(crate::log::SHOWN), r != AlreadyOpen);
            assert!(!text(r, false).contains(crate::log::SHOWN));
        }
    }
}
