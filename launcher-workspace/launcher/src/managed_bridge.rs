//! Publisher-direct ForgeCompat. Only needed in a trusted 1.8.9 Forge snapshot.
//! The signed client owns a pin, not a redistributable copy of upstream's GPL jar.
use super::*;
use reqwest::{StatusCode, blocking::Client, header, redirect::Policy};
use sha2::Sha512;
use std::{io::Write, time::Duration};

const URL: &str = "https://cdn.modrinth.com/data/NKspqYSQ/versions/5HBTqsUu/forgecompat-1.1.11%2B1.8.9.jar";
const SHA512: &str = "bc61d5085a696a61a812165cc6d306696b05e639506b88c8f2bbb9d58c30f51a6ab830b2244d78033758a6f0682015cf24d06990702b3853a5e134257051eefa";
const CACHE: &str = "forgecompat-1.1.11-1.8.9-81aa3fcd5c292aae.jar";

fn verify_bytes(bytes: &[u8]) -> Result<()> {
    ensure!(bytes.len() as u64 == FORGE_COMPAT.bytes
        && format!("{:x}", Sha512::digest(bytes)) == SHA512
        && format!("{:x}", Sha256::digest(bytes)) == FORGE_COMPAT.sha256,
        "ForgeCompat did not match the approved 1.8.9 release");
    Ok(())
}

fn publisher_download() -> Result<Vec<u8>> {
    let http = Client::builder().https_only(true).no_proxy().redirect(Policy::none())
        .user_agent("GoreClient-ForgeCompat/1 (goreclient.com)")
        .connect_timeout(Duration::from_secs(8)).timeout(Duration::from_secs(40)).build()?;
    let response = http.get(URL).header(header::ACCEPT_ENCODING, "identity").send()
        .context("Forge support needs a first download from Modrinth. Retry online or choose Normal.")?;
    ensure!(response.status() == StatusCode::OK && response.url().as_str() == URL
        && response.content_length().is_none_or(|n| n == FORGE_COMPAT.bytes)
        && response.headers().get(header::CONTENT_ENCODING).is_none_or(|v| v.as_bytes() == b"identity"),
        "Modrinth did not return the expected ForgeCompat file. Retry or choose Normal.");
    let mut bytes = Vec::with_capacity(FORGE_COMPAT.bytes as usize);
    response.take(FORGE_COMPAT.bytes + 1).read_to_end(&mut bytes)?;
    Ok(bytes)
}

#[cfg(not(test))]
fn fetch() -> Result<Vec<u8>> { publisher_download() }

#[cfg(test)]
fn fetch() -> Result<Vec<u8>> {
    let dir = std::env::var_os("GORE_MOD_FIXTURES").context("offline Forge fixture missing")?;
    Ok(fs::read(PathBuf::from(dir).join("forgecompat-1.1.11.jar"))?)
}

// data_folder already holds the full profile chain. Do not trust a writable
// cache as a loader path. Even a cache hit is copied, locked and reverified.
fn provision(data: &Path, get: impl FnOnce() -> Result<Vec<u8>>) -> Result<Vec<u8>> {
    let path = data.join(CACHE);
    let mut limit = FORGE_COMPAT.bytes;
    if let Ok((file, len)) = opened_jar(&path, &mut limit) {
        let mut bytes = Vec::with_capacity(len as usize);
        file.take(FORGE_COMPAT.bytes + 1).read_to_end(&mut bytes)?;
        if verify_bytes(&bytes).is_ok() { return Ok(bytes); }
    }
    let bytes = get()?;
    verify_bytes(&bytes)?;
    // Never overwrite or remove any existing player file. A stale or damaged
    // cache can still play with freshly verified bytes; cache is best effort.
    if !path.try_exists()? {
        let mut tmp = NamedTempFile::new_in(data)?;
        tmp.write_all(&bytes)?;
        tmp.as_file_mut().sync_all()?;
        if let Err(error) = tmp.persist_noclobber(&path) {
            if error.error.kind() != io::ErrorKind::AlreadyExists {
                return Err(error.error).context("Could not cache the Forge bridge");
            }
        }
    }
    Ok(bytes)
}

pub(super) fn stage_if_required(data: &Path, staged: &mut StagedMods, seen: &mut HashSet<String>) -> Result<()> {
    if !seen.iter().any(|id| id.starts_with("legacyforge-")) { return Ok(()); }
    ensure!(!seen.contains("java3d_vecmath"), "Forge support already supplies vecmath; remove the duplicate JAR");
    // Older installs may contain the pinned bridge under any name. inspect_with
    // authenticated that exact jar (and rejected an unrelated provides alias).
    if seen.contains(FORGE_COMPAT.id) { return Ok(()); }
    let bytes = provision(data, fetch)?;
    let path = staged._temp.path().join("gore-forgecompat.jar");
    {
        let mut out = File::create_new(&path)?;
        out.write_all(&bytes)?;
        out.sync_all()?;
    }
    let mut remaining = FORGE_COMPAT.bytes;
    let (mut file, len) = opened_jar(&path, &mut remaining)?;
    let id = inspect_for(BufReader::new(&mut file), seen, GameLine::Ornithe189)?;
    verify_pin(&mut file, len, &id, FORGE_COMPAT)?;
    staged._holds.push(file);
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cache_never_trusts_altered_bytes_or_overwrites_an_existing_file() -> Result<()> {
        if std::env::var_os("GORE_MOD_FIXTURES").is_none() { return Ok(()); }
        let d = tempfile::tempdir()?;
        let data = d.path();
        let bytes = provision(data, fetch)?;
        assert_eq!(provision(data, || panic!("cache should be reused"))?, bytes);
        let mut broken = bytes.clone();
        broken[300] ^= 1;
        fs::write(data.join(CACHE), &broken)?;
        assert!(provision(data, || Ok(broken.clone())).is_err());
        assert_eq!(provision(data, fetch)?, bytes);
        assert_eq!(fs::read(data.join(CACHE))?, broken);
        Ok(())
    }
}

