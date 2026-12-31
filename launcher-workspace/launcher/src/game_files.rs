//! Gore's own game files. They are ordinary files in `<data>/game`, fetched from our update server the first
//! time they are needed. This signed launcher knows the exact SHA-256 of each one, so nothing else is ever used.
use anyhow::{Context, Result, ensure};
use std::{io::Read, path::{Path, PathBuf}, sync::OnceLock, time::Duration};

#[cfg(windows)]
#[allow(dead_code)]
mod custody { include!("vendor_jbr_windows.inc.rs"); }

fn package_lock(path: &Path) -> Result<std::fs::File> {
    let mut options = std::fs::OpenOptions::new();
    options.read(true).write(true).create(true).truncate(false);
    #[cfg(windows)]
    {
        use std::os::windows::fs::OpenOptionsExt;
        use windows_sys::Win32::Storage::FileSystem::{FILE_FLAG_OPEN_REPARSE_POINT, FILE_SHARE_READ, FILE_SHARE_WRITE};
        options.custom_flags(FILE_FLAG_OPEN_REPARSE_POINT).share_mode(FILE_SHARE_READ | FILE_SHARE_WRITE);
    }
    let file = options.open(path)?;
    #[cfg(windows)]
    custody::ordinary(&file, false)?;
    let start = std::time::Instant::now();
    loop {
        match file.try_lock() {
            Ok(()) => return Ok(file),
            Err(std::fs::TryLockError::Error(err)) => return Err(err.into()),
            Err(std::fs::TryLockError::WouldBlock) => {
                ensure!(start.elapsed() < Duration::from_secs(180), "Timed out waiting for the game package");
                std::thread::sleep(Duration::from_millis(50));
            }
        }
    }
}

fn transient(error: &anyhow::Error) -> bool {
    if let Some(e) = error.downcast_ref::<reqwest::Error>() {
        return e.is_timeout() || e.is_body();
    }
    use std::io::ErrorKind::*;
    error.downcast_ref::<std::io::Error>().is_some_and(|e|
        matches!(e.kind(), TimedOut | ConnectionReset | ConnectionAborted | UnexpectedEof | Interrupted))
}

const ORIGIN: &str = "https://updates.goreclient.com/gore/files";
static DATA: OnceLock<PathBuf> = OnceLock::new();

pub(crate) struct GameFile { name: &'static str, sha256: &'static str, bytes: u64, loaded: OnceLock<Vec<u8>> }
impl GameFile {
    const fn new(name: &'static str, sha256: &'static str, bytes: u64) -> Self { Self { name, sha256, bytes, loaded: OnceLock::new() } }
    fn check(&self, found: &[u8]) -> bool { found.len() as u64 == self.bytes && sha256(found) == self.sha256 }
    /// The verified bytes, from the disk or else from our server.
    pub(crate) fn read(&self) -> Result<&[u8]> {
        #[cfg(test)]
        if DATA.get().is_none() {
            let built = tests::BUILT.iter().find(|f| f.0 == self.name).context("no such file")?.1;
            return Ok(built);
        }
        if let Some(found) = self.loaded.get() { return Ok(found); }
        let folder = DATA.get().context("the Gore Client folder is not set")?.join("game");
        let found = self.obtain(&folder, || self.download())?;
        Ok(self.loaded.get_or_init(|| found))
    }
    fn cached(&self, path: &Path) -> Result<Option<Vec<u8>>> {
        match std::fs::symlink_metadata(path) {
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => return Ok(None),
            Err(e) => return Err(e.into()),
            Ok(meta) => ensure!(meta.is_file(), "Expected an ordinary game package"),
        }
        #[cfg(windows)]
        let file = custody::held_file(path)?;
        #[cfg(not(windows))]
        let file = std::fs::File::open(path)?;
        if file.metadata()?.len() != self.bytes { return Ok(None); }
        let mut bytes = Vec::with_capacity(self.bytes as usize);
        file.take(self.bytes + 1).read_to_end(&mut bytes)?;
        Ok(self.check(&bytes).then_some(bytes))
    }

    // Startup prefetch and Play run in different processes. Serialize only
    // requests for this one destination and check again after the owner exits.
    fn obtain(&self, folder: &Path, fetch: impl Fn() -> Result<Vec<u8>>) -> Result<Vec<u8>> {
        let path = folder.join(self.name);
        std::fs::create_dir_all(folder)?;
        #[cfg(windows)]
        let _dirs = custody::hold_chain(folder)?;
        if let Some(bytes) = self.cached(&path)? { return Ok(bytes); }
        let _guard = package_lock(&folder.join(format!(".{}.lock", self.name)))?;
        if let Some(bytes) = self.cached(&path)? { return Ok(bytes); }

        let mut attempt = 1;
        let fresh = loop {
            match fetch() {
                Ok(bytes) => break bytes,
                Err(error) if attempt < 3 && transient(&error) => {
                    std::thread::sleep(Duration::from_millis(300 * attempt));
                    attempt += 1;
                }
                Err(error) => return Err(error).with_context(|| format!("Could not download {}", self.name)),
            }
        };
        ensure!(self.check(&fresh), "{} did not arrive intact. Try again.", self.name);
        let mut file = tempfile::NamedTempFile::new_in(folder)?;
        std::io::Write::write_all(&mut file, &fresh)?;
        file.as_file().sync_all()?;
        file.persist(&path).map_err(|err| err.error)?;
        // A failed disk operation or a blocked file must not be used from memory.
        self.cached(&path)?.context("The saved game package could not be verified")
    }
    fn download(&self) -> Result<Vec<u8>> {
        let client = reqwest::blocking::Client::builder().https_only(true).redirect(reqwest::redirect::Policy::none())
            .connect_timeout(Duration::from_secs(15)).timeout(Duration::from_secs(180)).build()?;
        let response = client.get(format!("{ORIGIN}/{}/{}", self.sha256, self.name)).send()?;
        ensure!(response.status() == reqwest::StatusCode::OK, "the update server answered {}", response.status());
        let mut fresh = Vec::with_capacity(self.bytes as usize);
        response.take(self.bytes + 1).read_to_end(&mut fresh)?;
        Ok(fresh)
    }
}
pub(crate) fn sha256(bytes: &[u8]) -> String { use sha2::Digest; format!("{:x}", sha2::Sha256::digest(bytes)) }

include!("game_files_list.rs");

pub(crate) fn at(data: &Path) {
    if let Ok(data) = std::path::absolute(data) { let _ = DATA.set(data); }
}
/// Gets everything ready while the launcher is open, so that Play does not have to wait.
pub(crate) fn prepare(data: &Path) {
    at(data);
    let _ = std::thread::Builder::new().name("gore-game-files".into()).spawn(|| {
        for file in ALL { if let Err(error) = file.read() { eprintln!("event=game_file_waiting name={} reason={error:#}", file.name); } }
    });
}

#[cfg(test)]
pub(crate) mod tests {
    use super::*;
    pub(crate) const BUILT: [(&str, &[u8]); 5] = [
        ("gore-vulkan.jar", include_bytes!("../vulkan/gore-vulkan.jar")),
        ("packs-1.2.0+ornithe-1.8.9.jar", include_bytes!("../vendor/packs-1.2.0+ornithe-1.8.9.jar")),
        ("gore-client-1710.jar", include_bytes!("../gore-client-1710.jar")),
        ("gore-celeritas-1710.jar", include_bytes!("../1710-preview/celeritas-stage04.jar")),
        ("gore-pylon-abi-1710.jar", include_bytes!("../1710-preview/pylon-abi-stage04.jar")),
    ];
    #[test]
    fn game_files_are_the_reviewed_ones() {
        for file in ALL { assert!(file.check(BUILT.iter().find(|f| f.0 == file.name).unwrap().1), "{}", file.name); }
        assert_eq!(sha256(include_bytes!("../../gore-client.jar")), CLIENT_189_SHA256);
    }
    #[test]
    fn game_files_repair_themselves_and_refuse_others() {
        let folder = tempfile::tempdir().unwrap();
        let good = BUILT[4].1.to_vec();
        let path = folder.path().join(BRIDGE_1710.name);
        assert!(BRIDGE_1710.obtain(folder.path(), || Ok(b"something else".to_vec())).is_err() && !path.exists());
        assert!(BRIDGE_1710.obtain(folder.path(), || anyhow::bail!("offline")).is_err());
        assert_eq!(BRIDGE_1710.obtain(folder.path(), || Ok(good.clone())).unwrap(), good);
        assert_eq!(BRIDGE_1710.obtain(folder.path(), || panic!("no download needed")).unwrap(), good);
        std::fs::write(&path, b"damaged").unwrap();
        assert_eq!(BRIDGE_1710.obtain(folder.path(), || Ok(good.clone())).unwrap(), good);
        assert_eq!(std::fs::read(&path).unwrap(), good);
    }

    #[test]
    fn game_files_background_and_play_share_one_fetch() {
        let folder = tempfile::tempdir().unwrap();
        let starts = std::sync::Barrier::new(4);
        let calls = std::sync::atomic::AtomicUsize::new(0);
        std::thread::scope(|scope| {
            for _ in 0..4 {
                scope.spawn(|| {
                    starts.wait();
                    let bytes = BRIDGE_1710.obtain(folder.path(), || {
                        calls.fetch_add(1, std::sync::atomic::Ordering::SeqCst);
                        std::thread::sleep(Duration::from_millis(80));
                        Ok(BUILT[4].1.to_vec())
                    }).unwrap();
                    assert_eq!(bytes, BUILT[4].1);
                });
            }
        });
        assert_eq!(calls.load(std::sync::atomic::Ordering::SeqCst), 1);
    }

    #[test]
    fn game_files_permanent_errors_and_bad_bytes_never_replace_cache() {
        let folder = tempfile::tempdir().unwrap();
        let path = folder.path().join(BRIDGE_1710.name);
        std::fs::write(&path, b"old").unwrap();
        let calls = std::cell::Cell::new(0);
        let denied = BRIDGE_1710.obtain(folder.path(), || {
            calls.set(calls.get()+1);
            Err(std::io::Error::from(std::io::ErrorKind::PermissionDenied).into())
        });
        assert!(denied.is_err());
        assert_eq!(calls.get(), 1);
        let mut bad = BUILT[4].1.to_vec();
        bad[0] ^= 1;
        assert!(BRIDGE_1710.obtain(folder.path(), || Ok(bad.clone())).is_err());
        assert_eq!(std::fs::read(path).unwrap(), b"old");
    }

    #[test]
    fn game_files_transient_failure_has_a_bounded_retry() {
        let folder = tempfile::tempdir().unwrap();
        let calls = std::cell::Cell::new(0);
        let result = BRIDGE_1710.obtain(folder.path(), || {
            calls.set(calls.get()+1);
            Err(std::io::Error::from(std::io::ErrorKind::ConnectionReset).into())
        });
        assert!(result.is_err());
        assert_eq!(calls.get(), 3);
        assert!(!folder.path().join(BRIDGE_1710.name).exists());
    }

    #[test]
    fn game_files_invalid_destination_stops_before_fetch() {
        let folder = tempfile::tempdir().unwrap();
        std::fs::create_dir(folder.path().join(BRIDGE_1710.name)).unwrap();
        assert!(BRIDGE_1710.obtain(folder.path(), || panic!("unexpected network request")).is_err());
    }

}
