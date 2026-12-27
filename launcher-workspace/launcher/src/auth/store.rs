use super::{Identity, Store, StoredSession};
use anyhow::{Context, Result, ensure};
use std::path::Path;
use zeroize::Zeroizing;

const MAX_RECORD: usize = 64 * 1024;

pub(super) struct PlatformStore {
    #[cfg(windows)]
    path: std::path::PathBuf,
    #[cfg(target_os = "linux")]
    entry: keyring::Entry,
}

impl PlatformStore {
    pub(super) fn new(root: &Path, identity: &Identity) -> Result<Self> {
        Self::new_scoped(root, identity, "")
    }

    pub(super) fn new_scoped(root: &Path, identity: &Identity, scope: &str) -> Result<Self> {
        ensure!(
            scope
                .bytes()
                .all(|c| c.is_ascii_alphanumeric() || c == b'-'),
            "invalid protected record scope"
        );
        let key = format!("{}{scope}", identity.key());
        #[cfg(windows)]
        {
            let path = root.join("auth").join(format!("{key}.dpapi"));
            Ok(Self { path })
        }
        #[cfg(target_os = "linux")]
        {
            use sha2::{Digest, Sha256};
            let data_directory = Sha256::digest(root.as_os_str().as_encoded_bytes());
            let user = format!("{data_directory:x}-{key}");
            let entry = keyring::Entry::new("gg.wiped.minecraft-auth", &user)
                .context("open the Linux Secret Service entry")?;
            Ok(Self { entry })
        }
        #[cfg(not(any(windows, target_os = "linux")))]
        {
            let _ = (root, identity);
            anyhow::bail!("secure authentication storage requires Windows or Linux");
        }
    }

    pub(super) fn load_record<T: serde::de::DeserializeOwned>(&self) -> Result<Option<T>> {
        let Some(bytes) = self.read()? else {
            return Ok(None);
        };
        ensure!(
            bytes.len() <= MAX_RECORD,
            "protected record exceeds its size limit"
        );
        serde_json::from_slice(&bytes).context("read the protected Gore record format")
    }

    pub(super) fn save_record<T: serde::Serialize>(&self, record: &T) -> Result<()> {
        let mut bytes = Zeroizing::new(serde_json::to_vec(record)?);
        ensure!(
            bytes.len() <= MAX_RECORD,
            "protected record exceeds its size limit"
        );
        self.write(bytes.as_mut_slice())
    }

    pub(super) fn remove(&self) -> Result<()> {
        #[cfg(windows)]
        {
            match std::fs::remove_file(&self.path) {
                Ok(()) => Ok(()),
                Err(error) if error.kind() == std::io::ErrorKind::NotFound => Ok(()),
                Err(error) => Err(error).context("remove protected account"),
            }
        }
        #[cfg(target_os = "linux")]
        {
            match self.entry.delete_credential() {
                Ok(()) | Err(keyring::Error::NoEntry) => Ok(()),
                Err(error) => Err(error).context("remove protected account"),
            }
        }
        #[cfg(not(any(windows, target_os = "linux")))]
        anyhow::bail!("secure authentication storage is unavailable")
    }

    #[cfg(windows)]
    fn read(&self) -> Result<Option<Zeroizing<Vec<u8>>>> {
        use std::{
            fs::File,
            io::{self, Read},
        };
        let encrypted = match File::open(&self.path) {
            Ok(file) => file,
            Err(error) if error.kind() == io::ErrorKind::NotFound => return Ok(None),
            Err(error) => return Err(error).context("read the protected Gore session"),
        };
        let mut bytes = Vec::new();
        // DPAPI adds headers to the protected record.
        encrypted
            .take((MAX_RECORD + 4097) as u64)
            .read_to_end(&mut bytes)?;
        ensure!(
            bytes.len() <= MAX_RECORD + 4096,
            "protected session exceeds its size limit"
        );
        Ok(Some(windows_dpapi::transform(&mut bytes, false)?))
    }

    #[cfg(windows)]
    fn write(&self, bytes: &mut [u8]) -> Result<()> {
        use std::{fs, io::Write};
        let encrypted = windows_dpapi::transform(bytes, true)?;
        let parent = self
            .path
            .parent()
            .context("protected session has no directory")?;
        fs::create_dir_all(parent)?;
        let mut staging = tempfile::NamedTempFile::new_in(parent)?;
        staging.write_all(&encrypted)?;
        staging.as_file().sync_all()?;
        staging
            .persist(&self.path)
            .context("publish the protected Gore session")?;
        Ok(())
    }

    #[cfg(target_os = "linux")]
    fn read(&self) -> Result<Option<Zeroizing<Vec<u8>>>> {
        match self.entry.get_secret() {
            Ok(secret) => Ok(Some(Zeroizing::new(secret))),
            Err(keyring::Error::NoEntry) => Ok(None),
            Err(error) => Err(error).context("read the Gore session from Linux Secret Service"),
        }
    }

    #[cfg(target_os = "linux")]
    fn write(&self, bytes: &mut [u8]) -> Result<()> {
        self.entry
            .set_secret(bytes)
            .context("save the Gore session in Linux Secret Service")
    }

    #[cfg(not(any(windows, target_os = "linux")))]
    fn read(&self) -> Result<Option<Zeroizing<Vec<u8>>>> {
        anyhow::bail!("secure authentication storage is unavailable")
    }

    #[cfg(not(any(windows, target_os = "linux")))]
    fn write(&self, _: &mut [u8]) -> Result<()> {
        anyhow::bail!("secure authentication storage is unavailable")
    }
}

impl Store for PlatformStore {
    fn load(&self) -> Result<Option<StoredSession>> {
        self.load_record()
    }

    fn save(&self, session: &StoredSession) -> Result<()> {
        self.save_record(session)
    }
}

#[cfg(windows)]
mod windows_dpapi {
    use anyhow::{Context, Result};
    use std::{io, ptr, slice};
    use windows_sys::Win32::{
        Foundation::LocalFree,
        Security::Cryptography::{
            CRYPT_INTEGER_BLOB, CRYPTPROTECT_UI_FORBIDDEN, CryptProtectData, CryptUnprotectData,
        },
    };
    use zeroize::{Zeroize, Zeroizing};

    pub(super) fn transform(input: &mut [u8], protect: bool) -> Result<Zeroizing<Vec<u8>>> {
        let input = CRYPT_INTEGER_BLOB {
            cbData: u32::try_from(input.len()).context("DPAPI input is too large")?,
            pbData: input.as_mut_ptr(),
        };
        let mut output = CRYPT_INTEGER_BLOB {
            cbData: 0,
            pbData: ptr::null_mut(),
        };
        // DPAPI reads the input buffer for the duration of this call. On success it
        // transfers an output allocation that must be released with LocalFree.
        let ok = unsafe {
            if protect {
                CryptProtectData(
                    &input,
                    ptr::null(),
                    ptr::null(),
                    ptr::null(),
                    ptr::null(),
                    CRYPTPROTECT_UI_FORBIDDEN,
                    &mut output,
                )
            } else {
                CryptUnprotectData(
                    &input,
                    ptr::null_mut(),
                    ptr::null(),
                    ptr::null(),
                    ptr::null(),
                    CRYPTPROTECT_UI_FORBIDDEN,
                    &mut output,
                )
            }
        };
        if ok == 0 {
            return Err(io::Error::last_os_error())
                .context("protect or unlock the Gore session with Windows DPAPI");
        }
        if output.pbData.is_null() {
            return Ok(Zeroizing::new(Vec::new()));
        }
        // The output contains exactly cbData bytes and is uniquely owned here.
        let data = unsafe { slice::from_raw_parts_mut(output.pbData, output.cbData as usize) };
        let copy = Zeroizing::new(data.to_vec());
        data.zeroize();
        unsafe { LocalFree(output.pbData.cast()) };
        Ok(copy)
    }
}

#[cfg(all(test, windows))]
mod tests {
    use super::*;
    use crate::auth::{CachedGame, ProviderKind};

    #[test]
    fn persists_rotated_tokens_as_protected_data() -> Result<()> {
        let dir = tempfile::tempdir()?;
        let issuer = Identity {
            provider: ProviderKind::Legacy,
            application_id: "1234567890abcdef".into(),
        };
        let store = PlatformStore::new(dir.path(), &issuer)?;
        assert!(store.load()?.is_none());
        let mut session = StoredSession {
            binding: None,
            issuer,
            refresh_token: "initial-refresh-fixture".into(),
            game: CachedGame {
                skin_sha256: None,
                name: "Tester".into(),
                id: "0123456789abcdef0123456789abcdef".into(),
                access_token: "game-token-fixture".into(),
                expires_at: 100,
            },
        };
        store.save(&session)?;
        session.refresh_token = "rotated-refresh-fixture".into();
        store.save(&session)?;
        let disk = std::fs::read(&store.path)?;
        assert!(
            !disk
                .windows(23)
                .any(|chunk| chunk == b"rotated-refresh-fixture")
        );
        let restored = store.load()?.context("session missing after save")?;
        assert!(restored.issuer == session.issuer);
        assert_eq!(restored.refresh_token, session.refresh_token);
        assert_eq!(restored.game.access_token, session.game.access_token);
        Ok(())
    }
}
