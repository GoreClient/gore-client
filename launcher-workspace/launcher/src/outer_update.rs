//! Bring an outdated GoreClient.exe up to date. Installed updaters never replace themselves,
//! but every one of them starts this launcher from the signed package. The updater is
//! pinned here by length and SHA-256, so the signed launcher digest also authorizes its bytes.
use anyhow::{Context, Result, ensure};
use sha2::{Digest, Sha256};
use std::{
    ffi::OsStr,
    fs,
    io::{Read, Write},
    path::{Component, Path, PathBuf},
    time::Duration,
};

const NAME: &str = "GoreClient.exe";
pub(crate) const SHA256: &str = "a002e04e55f8985a019819cc69036e5fbfc55e0b0903ebae3aa1809a1c0acf78";
pub(crate) const BYTES: u64 = 3063808;
const URL: &str = "https://updates.goreclient.com/gore/bootstrap/a002e04e55f8985a019819cc69036e5fbfc55e0b0903ebae3aa1809a1c0acf78/GoreClient.exe";

/// Best effort and off the UI thread: any failure leaves the current updater untouched.
pub(crate) fn start(profile: &Path) {
    if !public_profile(profile) { return; }
    let _ = std::thread::Builder::new().name("gore-updater-refresh".into()).spawn(|| {
        if let Err(error) = refresh() { eprintln!("Updater refresh skipped: {error:#}"); }
    });
}

/// Public profiles (`GoreClient-Friends`, `GoreClient`). Private previews keep their own supervisor.
fn public_profile(profile: &Path) -> bool {
    !profile.components().any(|c| matches!(c, Component::Normal(n) if n.eq_ignore_ascii_case("GoreClient-Preview")))
}

fn sha(bytes: &[u8]) -> String { format!("{:x}", Sha256::digest(bytes)) }

// Only the installed updater of 0.1.13 may be replaced here.
const PREDECESSOR_SHA256: &str = "a2aded625c1214ad551add6efb5a7811ed40e00db903338fb8253c2fde209b94";
const PREDECESSOR_BYTES: u64 = 3_063_808;
const MAX_OUTER: u64 = 64 * 1024 * 1024;

#[derive(Debug, PartialEq, Eq)]
enum Generation { Current, ReviewedPredecessor, Unknown }
fn generation(len: u64, digest: &str) -> Generation {
    if len == BYTES && digest == SHA256 { Generation::Current }
    else if len == PREDECESSOR_BYTES && digest == PREDECESSOR_SHA256 { Generation::ReviewedPredecessor }
    else { Generation::Unknown }
}

#[cfg(windows)]
#[allow(dead_code)]
mod custody { include!("vendor_jbr_windows.inc.rs"); }

#[cfg(windows)]
fn held_image_generation(path: &Path) -> Result<Generation> {
    let file = custody::held_file(path)?;
    let length = file.metadata()?.len();
    ensure!(length > 0 && length <= MAX_OUTER, "unexpected updater size");
    let mut bytes = Vec::new();
    file.take(MAX_OUTER + 1).read_to_end(&mut bytes)?;
    ensure!(bytes.len() as u64 == length, "updater changed while read");
    Ok(generation(length, &sha(&bytes)))
}

#[cfg(windows)]
fn refresh() -> Result<()> {
    let outer = parent_image()?;
    ensure!(outer.file_name().is_some_and(|n| n.eq_ignore_ascii_case(OsStr::new(NAME))), "not started by GoreClient.exe");
    let folder = outer.parent().context("updater folder")?;
    let _folder = custody::hold_chain(folder)?;
    match held_image_generation(&outer)? {
        Generation::Current => {
            crate::release_cleanup::retired_updaters(folder);
            return Ok(());
        }
        Generation::Unknown => anyhow::bail!("outer updater is not the reviewed predecessor"),
        Generation::ReviewedPredecessor => {}
    }
    let client = reqwest::blocking::Client::builder().https_only(true)
        .redirect(reqwest::redirect::Policy::none())
        .connect_timeout(Duration::from_secs(15)).timeout(Duration::from_secs(180)).build()?;
    let response = client.get(URL).send()?;
    ensure!(response.status() == reqwest::StatusCode::OK && response.url().as_str() == URL, "unexpected updater response");
    let mut bytes = Vec::with_capacity(BYTES as usize);
    response.take(BYTES + 1).read_to_end(&mut bytes)?;
    replace_reviewed(&outer, &bytes)
}

#[cfg(not(windows))]
fn refresh() -> Result<()> { anyhow::bail!("updater refresh is Windows only") }

// Do not delete or overwrite an unknown updater or a previous recovery copy.
// Retire only the exact predecessor, into a name owned by this transition.
#[cfg(windows)]
fn replace_reviewed(outer: &Path, bytes: &[u8]) -> Result<()> {
    ensure!(generation(bytes.len() as u64, &sha(bytes)) == Generation::Current,
        "updater download differs from the signed pin");
    let folder = outer.parent().context("updater folder")?;
    let retired = folder.join(format!("GoreClient.old-{PREDECESSOR_SHA256}.exe"));
    let mut incoming = tempfile::Builder::new().prefix(".GoreClient-").suffix(".tmp").tempfile_in(folder)?;
    incoming.write_all(bytes)?;
    incoming.as_file().sync_all()?;
    ensure!(held_image_generation(outer)? == Generation::ReviewedPredecessor,
        "parent updater generation changed");
    custody::move_new_slot(outer, &retired)?;
    let commit = (|| -> Result<()> {
        ensure!(held_image_generation(&retired)? == Generation::ReviewedPredecessor,
            "retired updater origin changed");
        incoming.persist_noclobber(outer).map_err(|e| e.error)?;
        Ok(())
    })();
    if let Err(error) = commit {
        custody::move_new_slot(&retired, outer).with_context(|| {
            format!("could not restore the retained predecessor after: {error:#}")
        })?;
        return Err(error);
    }
    Ok(())
}

#[cfg(windows)]
fn parent_image() -> Result<PathBuf> { parent_process().map(|p| p.1) }

/// The GoreClient.exe that started this launcher. It stays open for as long as the launcher does.
#[cfg(windows)]
pub(crate) fn parent_process() -> Result<(u32, PathBuf)> {
    use std::os::windows::ffi::OsStringExt;
    use windows_sys::Win32::{
        Foundation::{CloseHandle, INVALID_HANDLE_VALUE},
        System::{
            Diagnostics::ToolHelp::{CreateToolhelp32Snapshot, PROCESSENTRY32W, Process32FirstW, Process32NextW, TH32CS_SNAPPROCESS},
            Threading::{GetCurrentProcessId, OpenProcess, PROCESS_QUERY_LIMITED_INFORMATION, QueryFullProcessImageNameW},
        },
    };
    unsafe {
        let me = GetCurrentProcessId();
        let snapshot = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
        ensure!(snapshot != INVALID_HANDLE_VALUE, "process snapshot unavailable");
        let mut entry: PROCESSENTRY32W = std::mem::zeroed();
        entry.dwSize = std::mem::size_of::<PROCESSENTRY32W>() as u32;
        let mut parent = None;
        let mut more = Process32FirstW(snapshot, &mut entry) != 0;
        while more {
            if entry.th32ProcessID == me { parent = Some(entry.th32ParentProcessID); break; }
            more = Process32NextW(snapshot, &mut entry) != 0;
        }
        CloseHandle(snapshot);
        let parent = parent.context("parent process not found")?;
        let handle = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, 0, parent);
        ensure!(!handle.is_null(), "parent process unavailable");
        let mut buffer = vec![0u16; 32768];
        let mut length = buffer.len() as u32;
        let ok = QueryFullProcessImageNameW(handle, 0, buffer.as_mut_ptr(), &mut length);
        CloseHandle(handle);
        ensure!(ok != 0, "parent image unavailable");
        Ok((parent, PathBuf::from(std::ffi::OsString::from_wide(&buffer[..length as usize]))))
    }
}

#[cfg(not(windows))]
fn parent_image() -> Result<PathBuf> { anyhow::bail!("updater refresh is Windows only") }

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn only_the_public_profile_refreshes() {
        assert!(public_profile(Path::new(r"C:\Users\a\AppData\Local\GoreClient\updates\x")));
        assert!(public_profile(Path::new(r"C:\Users\a\AppData\Local\GoreClient-Friends\updates\gore-bootstrap-v1-vendor-jbr-pylon-no-lighting")));
        assert!(!public_profile(Path::new(r"C:\Users\a\AppData\Local\GoreClient-Preview\updates\x")));
    }
    #[test]
    fn only_exact_predecessor_can_be_retired() {
        assert_eq!(generation(PREDECESSOR_BYTES, PREDECESSOR_SHA256), Generation::ReviewedPredecessor);
        assert_eq!(generation(BYTES, SHA256), Generation::Current);
        assert_eq!(generation(PREDECESSOR_BYTES + 1, PREDECESSOR_SHA256), Generation::Unknown);
        assert_eq!(generation(BYTES, &sha(b"unrecognized generation")), Generation::Unknown);
    }

    #[test]
    fn pinned_identity_is_well_formed() {
        assert!(URL.contains(SHA256) && SHA256.len() == 64 && BYTES > 1_000_000);
    }
}
