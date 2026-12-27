//! Update without closing and opening the launcher by hand. Only GoreClient.exe installs updates, and it does
//! so when it starts. So a small copy of this program waits until GoreClient.exe has closed and opens it again.
use anyhow::{Context, Result, ensure};
use std::{
    io::{BufRead, BufReader, Read, Write},
    os::windows::{ffi::OsStringExt, process::CommandExt},
    path::{Path, PathBuf},
    process::{Command, Stdio},
    sync::mpsc,
    time::Duration,
};
use windows_sys::Win32::{
    Foundation::{CloseHandle, WAIT_OBJECT_0},
    System::Threading::{CREATE_NO_WINDOW, OpenProcess, PROCESS_QUERY_LIMITED_INFORMATION, PROCESS_SYNCHRONIZE, QueryFullProcessImageNameW, WaitForSingleObject},
    UI::WindowsAndMessaging::{ASFW_ANY, AllowSetForegroundWindow},
};

pub(crate) const ARGUMENT: &str = "--gore-reopen";
const WAITING: &str = "GORE-WAITING-v1";
/// The launcher closes in well under a second. If it does not close at all, nothing is opened.
const PATIENCE: u32 = 90_000;

fn command(program: &Path, folder: &Path) -> Command {
    let mut c = Command::new(program);
    // Not in the release folder: the next version removes that one.
    c.current_dir(folder).env_remove("GORE_DATA_DIR").env_remove("WIPED_DATA_DIR").stdin(Stdio::null()).stderr(Stdio::null());
    c
}

/// Start the helper. When this returns Ok it is watching GoreClient.exe, and the launcher can close.
pub(crate) fn after_this_closes() -> Result<()> {
    let (id, outer) = crate::outer_update::parent_process()?;
    let folder = outer.parent().context("updater folder")?;
    let mut child = command(&std::env::current_exe()?, folder)
        .arg(ARGUMENT).arg(id.to_string()).creation_flags(CREATE_NO_WINDOW).stdout(Stdio::piped()).spawn()?;
    let out = child.stdout.take().context("helper pipe")?;
    let (tx, rx) = mpsc::channel();
    std::thread::spawn(move || {
        let mut line = String::new();
        let _ = BufReader::new(out.take(64)).read_line(&mut line);
        let _ = tx.send(line);
    });
    if rx.recv_timeout(Duration::from_secs(15)).is_ok_and(|line| line.trim() == WAITING) {
        // The updater's window may come to the front, as if the player had opened it.
        unsafe { AllowSetForegroundWindow(ASFW_ANY) };
        return Ok(());
    }
    let _ = child.kill();
    anyhow::bail!("the helper did not start")
}

/// The updater renames itself while it runs when it has been replaced; the new one has the old name.
fn to_open(image: PathBuf) -> PathBuf {
    let replaced = image.file_name().and_then(|n| n.to_str()).is_some_and(|n| n.starts_with("GoreClient.old-"));
    if replaced { image.with_file_name("GoreClient.exe") } else { image }
}

/// The helper's whole job.
pub(crate) fn wait_and_open(id: u32) -> Result<()> {
    let handle = unsafe { OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION | PROCESS_SYNCHRONIZE, 0, id) };
    ensure!(!handle.is_null(), "updater not found");
    let mut name = vec![0u16; 32768];
    let mut length = name.len() as u32;
    let known = unsafe { QueryFullProcessImageNameW(handle, 0, name.as_mut_ptr(), &mut length) } != 0;
    if known {
        println!("{WAITING}");
        std::io::stdout().flush()?;
    }
    let closed = known && unsafe { WaitForSingleObject(handle, PATIENCE) } == WAIT_OBJECT_0;
    unsafe { CloseHandle(handle) };
    ensure!(closed, "the launcher did not close");
    let outer = to_open(PathBuf::from(std::ffi::OsString::from_wide(&name[..length as usize])));
    command(&outer, outer.parent().context("updater folder")?).stdout(Stdio::null()).spawn()?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn a_replaced_updater_opens_under_its_own_name() {
        let p = |n: &str| PathBuf::from(r"C:\Users\a\Desktop").join(n);
        assert_eq!(to_open(p("GoreClient.old-a2ad.exe")), p("GoreClient.exe"));
        assert_eq!(to_open(p("GoreClient.exe")), p("GoreClient.exe"));
        assert_eq!(to_open(p("gore (2).exe")), p("gore (2).exe"));
    }
}
