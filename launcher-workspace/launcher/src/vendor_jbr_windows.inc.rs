// Windows helpers that hold files open, shared with the updater.
use anyhow::{Context, Result, ensure};
use std::{
    ffi::{OsString, c_void}, fs::{self, File, OpenOptions}, io,
    os::windows::{ffi::{OsStrExt, OsStringExt}, fs::OpenOptionsExt, io::AsRawHandle},
    path::{Component, Path, PathBuf, Prefix}, ptr::null_mut,
};
use windows_sys::Win32::{
    Storage::FileSystem::{BY_HANDLE_FILE_INFORMATION, FILE_ATTRIBUTE_REPARSE_POINT,
        FILE_FLAG_BACKUP_SEMANTICS, FILE_FLAG_OPEN_REPARSE_POINT, FILE_SHARE_READ,
        FILE_SHARE_WRITE, GetDriveTypeW, GetFileInformationByHandle, MoveFileExW, MOVEFILE_WRITE_THROUGH},
    System::{Com::CoTaskMemFree, WindowsProgramming::DRIVE_FIXED},
    UI::Shell::{FOLDERID_LocalAppData, SHGetKnownFolderPath},
};

fn wide_path(path: &Path) -> Vec<u16> {
    path.as_os_str().encode_wide().chain(Some(0)).collect()
}
fn drive_absolute(path: &Path) -> bool {
    let mut parts = path.components();
    matches!(parts.next(), Some(Component::Prefix(p)) if matches!(p.kind(), Prefix::Disk(_) | Prefix::VerbatimDisk(_)))
        && matches!(parts.next(), Some(Component::RootDir))
        && parts.all(|p| matches!(p, Component::Normal(s) if !s.encode_wide().any(|c| c == 0)))
}
pub(super) fn local_app_data() -> Result<PathBuf> {
    struct CoString(*mut u16);
    impl Drop for CoString {
        fn drop(&mut self) { unsafe { CoTaskMemFree(self.0.cast::<c_void>()) } }
    }
    let mut buffer = CoString(null_mut());
    // Shell owns this allocation. No environment-variable fallback for the install root.
    let status = unsafe { SHGetKnownFolderPath(&FOLDERID_LocalAppData, 0, null_mut(), &mut buffer.0) };
    ensure!(status >= 0 && !buffer.0.is_null(), "Local AppData was not found");
    let size = (0..32767).find(|&i| unsafe { *buffer.0.add(i) == 0 }).context("invalid known-folder path")?;
    let result = PathBuf::from(OsString::from_wide(unsafe { std::slice::from_raw_parts(buffer.0, size) }));
    ensure!(drive_absolute(&result), "Local AppData must be an absolute drive path");
    Ok(result)
}
pub(super) fn ordinary(handle: &File, directory: bool) -> Result<()> {
    let mut info = BY_HANDLE_FILE_INFORMATION::default();
    // Examine the opened object itself, not a path that might resolve another endpoint.
    if unsafe { GetFileInformationByHandle(handle.as_raw_handle().cast(), &mut info) } == 0 {
        return Err(io::Error::last_os_error().into());
    }
    let meta = handle.metadata()?;
    ensure!(info.dwFileAttributes & FILE_ATTRIBUTE_REPARSE_POINT == 0, "reparse point refused");
    if directory { ensure!(meta.is_dir(), "directory required"); }
    else { ensure!(meta.is_file() && info.nNumberOfLinks == 1, "unshared regular file required"); }
    Ok(())
}
pub(super) fn held_dir(path: &Path) -> Result<File> {
    // Allow normal directory access, but do not share DELETE while an ancestor is held.
    let file = OpenOptions::new().read(true).share_mode(FILE_SHARE_READ | FILE_SHARE_WRITE)
        .custom_flags(FILE_FLAG_OPEN_REPARSE_POINT | FILE_FLAG_BACKUP_SEMANTICS).open(path)?;
    ordinary(&file, true)?;
    Ok(file)
}
pub(super) fn held_file(path: &Path) -> Result<File> {
    // Deny writes or deletes while hashing, loading, and running the managed GUI.
    let file = OpenOptions::new().read(true).share_mode(FILE_SHARE_READ)
        .custom_flags(FILE_FLAG_OPEN_REPARSE_POINT).open(path)?;
    ordinary(&file, false)?;
    Ok(file)
}
pub(super) fn hold_chain(path: &Path) -> Result<Vec<File>> {
    ensure!(drive_absolute(path), "path must be on an absolute drive");
    let ancestors: Vec<_> = path.ancestors().collect();
    let drive = ancestors.last().context("missing Windows drive root")?;
    ensure!(unsafe { GetDriveTypeW(wide_path(drive).as_ptr()) } == DRIVE_FIXED,
        "this operation requires a local fixed drive");
    ancestors.into_iter().rev().map(held_dir).collect()
}
pub(super) fn create_dir(path: &Path) -> Result<File> {
    match fs::create_dir(path) {
        Ok(()) => {}
        Err(error) if error.kind() == io::ErrorKind::AlreadyExists => {}
        Err(error) => return Err(error.into()),
    }
    held_dir(path)
}
pub(super) fn present(path: &Path) -> Result<bool> {
    match fs::symlink_metadata(path) {
        Ok(_) => Ok(true), // presence is not trust
        Err(error) if error.kind() == io::ErrorKind::NotFound => Ok(false),
        Err(error) => Err(error.into()),
    }
}
pub(super) fn move_new_slot(source: &Path, target: &Path) -> Result<()> {
    // Same-volume only: no COPY_ALLOWED, no REPLACE_EXISTING.
    if unsafe {
        MoveFileExW(wide_path(source).as_ptr(), wide_path(target).as_ptr(), MOVEFILE_WRITE_THROUGH)
    } == 0 {
        return Err(io::Error::last_os_error()).context("commit new immutable release slot");
    }
    Ok(())
}

