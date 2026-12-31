//! Verify the bundled 1.8.9 client before a Play session can use it.
use anyhow::{Context, Result, ensure};
use sha2::{Digest, Sha256};
use std::{fs::File, io, path::Path};

#[cfg(windows)]
#[allow(dead_code)]
mod custody { include!("vendor_jbr_windows.inc.rs"); }

/// Keep the Windows read handle alive until Java exits. Only the release client
/// has a pin. An explicit standalone development JAR has no bundled privileges.
pub(crate) fn verify(
    requested: Option<&Path>,
    selected: Option<&Path>,
    bundled: &Path,
) -> Result<Option<File>> {
    let Some(selected) = selected else { return Ok(None) };
    if requested.is_some_and(|p| p != bundled)
        && !dunce::canonicalize(bundled).is_ok_and(|path| path == selected)
    {
        return Ok(None);
    }

    #[cfg(windows)]
    let mut file = custody::held_file(bundled).context("Cannot open the bundled Gore Client JAR")?;
    #[cfg(not(windows))]
    let mut file = File::open(bundled)?;
    ensure!(dunce::canonicalize(bundled)? == selected, "The bundled client path changed");
    let mut digest = Sha256::new();
    io::copy(&mut file, &mut digest).context("Cannot verify the bundled Gore Client JAR")?;
    ensure!(
        format!("{:x}", digest.finalize()) == crate::game_files::CLIENT_189_SHA256,
        "The bundled Gore Client JAR failed verification. Reinstall the signed release before playing."
    );
    Ok(Some(file))
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fs;

    #[test]
    fn verified_client_is_held_for_play() -> Result<()> {
        let temp = tempfile::tempdir()?;
        let path = temp.path().join("client.jar");
        fs::write(&path, include_bytes!("../../gore-client.jar"))?;
        let actual = dunce::canonicalize(&path)?;
        assert!(verify(None, Some(&actual), &path)?.is_some());
        let guard = verify(Some(&path), Some(&actual), &path)?.unwrap();
        #[cfg(windows)]
        assert!(fs::OpenOptions::new().write(true).open(&path).is_err());
        drop(guard);
        let mut changed = fs::read(&path)?;
        changed[0] ^= 1;
        fs::write(&path, changed)?;
        assert!(verify(None, Some(&actual), &path).is_err());
        assert!(verify(Some(&path), Some(&actual), &path).is_err());
        Ok(())
    }

    #[test]
    fn explicit_other_jar_and_vanilla_never_gain_bundled_status() -> Result<()> {
        let temp = tempfile::tempdir()?;
        let path = temp.path().join("client.jar");
        let other = temp.path().join("other.jar");
        fs::write(&other, b"other")?;
        let actual = dunce::canonicalize(&other)?;
        assert!(verify(None, None, &path)?.is_none());
        assert!(verify(Some(&other), Some(&actual), &path)?.is_none());
        assert!(verify(None, Some(&actual), &path).is_err());
        Ok(())
    }
}
