use anyhow::{Context, Result, ensure};
use base64::{Engine, engine::general_purpose::STANDARD};
use p256::ecdsa::{Signature, VerifyingKey, signature::Verifier};
use reqwest::{Url, blocking::Client, redirect::Policy};
use serde::Deserialize;
use sha2::{Digest, Sha256};
use std::{
    fs,
    io::{self, Read, Write},
    path::{Component, Path, PathBuf},
    process::{Command, Stdio},
    time::Duration,
};

// Set both values during release provisioning. An unfinished configuration does no network I/O.
const MANIFEST_URL: Option<&str> = None;
const PUBLIC_KEY_SEC1_BASE64: Option<&str> = None;
pub(crate) const MAX_MANIFEST: u64 = 32 * 1024;
const MAX_ARTIFACT: u64 = 512 * 1024 * 1024;
pub(crate) const MAX_EXPANDED: u64 = 2 * 1024 * 1024 * 1024;

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
pub(crate) struct Manifest {
    pub(crate) version: String,
    pub(crate) platform: String,
    pub(crate) download: String,
    pub(crate) bytes: u64,
    pub(crate) sha256: String,
    pub(crate) launcher_sha256: String,
    pub(crate) client_sha256: String,
    pub(crate) webview_sha256: String,
    signature: String,
}

pub fn configured() -> bool {
    MANIFEST_URL.is_some() && PUBLIC_KEY_SEC1_BASE64.is_some()
}

pub(crate) fn numeric_version(text: &str) -> Result<[u32; 3]> {
    let segments: Vec<_> = text.split('.').collect();
    ensure!(segments.len() == 3, "expected a three-part release version");
    let mut version = [0; 3];
    for i in 0..3 {
        ensure!(!segments[i].is_empty() && segments[i].bytes().all(|b| b.is_ascii_digit()), "invalid release version");
        version[i] = segments[i].parse()?;
    }
    Ok(version)
}

pub(crate) fn verified_manifest(document: &[u8], origin: &Url, public_key: &str) -> Result<(Manifest, Url)> {
    ensure!(document.len() as u64 <= MAX_MANIFEST, "update manifest exceeds size limit");
    let manifest: Manifest = serde_json::from_slice(document)?;
    ensure!(manifest.platform == "windows-x86_64", "release is for another platform");
    numeric_version(&manifest.version)?;
    let remote = Url::parse(&manifest.download)?;
    ensure!(remote.origin() == origin.origin() && remote.username().is_empty() && remote.password().is_none(), "release URL must use the update origin");
    ensure!(manifest.bytes > 0 && manifest.bytes <= MAX_ARTIFACT, "invalid update size");
    ensure!(manifest.sha256.len() == 64 && manifest.sha256.bytes().all(|byte| byte.is_ascii_hexdigit()), "invalid update checksum");
    for checksum in [&manifest.launcher_sha256, &manifest.client_sha256, &manifest.webview_sha256] {
        ensure!(checksum.len() == 64 && checksum.bytes().all(|byte| byte.is_ascii_hexdigit()),
            "invalid bundle checksum");
    }
    let key = owner_key(public_key)?;
    let signature = Signature::from_slice(&STANDARD.decode(&manifest.signature)?)?;
    let signed = format!("gore-update-v1\n{}\n{}\n{}\n{}\n{}\n{}\n{}\n{}\n",
        manifest.version, manifest.platform, remote.as_str(), manifest.bytes, manifest.sha256,
        manifest.launcher_sha256, manifest.client_sha256, manifest.webview_sha256);
    key.verify(signed.as_bytes(), &signature).context("update signature is invalid")?;
    Ok((manifest, remote))
}

pub(crate) fn owner_key(text: &str) -> Result<VerifyingKey> {
    let bytes = STANDARD.decode(text)?;
    ensure!(bytes.len() == 65 && bytes.first() == Some(&4) && STANDARD.encode(&bytes) == text,
        "expected a canonical uncompressed P-256 public pin");
    Ok(VerifyingKey::from_sec1_bytes(&bytes)?)
}

pub(crate) fn copy_signed_archive(
    mut response: impl Read, mut output: impl Write, manifest: &Manifest,
    check: impl Fn() -> Result<()>,
) -> Result<()> {
    let mut hash = Sha256::new();
    let mut total = 0u64;
    let mut buffer = [0; 32768];
    loop {
        check()?;
        let n = response.read(&mut buffer)?;
        if n == 0 { break; }
        total += n as u64;
        ensure!(total <= manifest.bytes, "update length exceeds signed length");
        output.write_all(&buffer[..n])?;
        hash.update(&buffer[..n]);
    }
    ensure!(total == manifest.bytes && format!("{:x}", hash.finalize()).eq_ignore_ascii_case(&manifest.sha256),
        "download did not match its signed checksum");
    Ok(())
}

fn release_dir(data: &Path, version: &str) -> PathBuf {
    data.join("updates").join("releases").join(version)
}

fn verified_launcher(directory: &Path, manifest: &Manifest) -> Result<PathBuf> {
    for (name, checksum) in [
        ("gore.exe", &manifest.launcher_sha256),
        ("gore-client.jar", &manifest.client_sha256),
        ("WebView2Loader.dll", &manifest.webview_sha256),
    ] {
        let mut input = fs::File::open(directory.join(name))?;
        ensure!(input.metadata()?.len() <= 64 * 1024 * 1024, "{name} exceeds size limit");
        let mut hash = Sha256::new();
        io::copy(&mut input, &mut hash)?;
        ensure!(format!("{:x}", hash.finalize()).eq_ignore_ascii_case(checksum), "{name} checksum differs");
    }
    Ok(directory.join("gore.exe"))
}

pub(crate) fn valid_component(part: &str) -> bool {
    if part.is_empty() || part.ends_with([' ', '.']) ||
        !part.bytes().all(|c| c.is_ascii_alphanumeric() || b"_.-+ ()[]".contains(&c)) {
        return false;
    }
    let device = part.split('.').next().unwrap_or_default().trim_end().to_ascii_uppercase();
    !matches!(device.as_str(), "CON" | "PRN" | "AUX" | "NUL") &&
        !(device.len() == 4 && (device.starts_with("COM") || device.starts_with("LPT")) &&
            device.as_bytes()[3].is_ascii_digit())
}

pub fn next_launcher(data: &Path, local: &str) -> Result<Option<PathBuf>> {
    let (Some(url), Some(public_key)) = (MANIFEST_URL, PUBLIC_KEY_SEC1_BASE64) else { return Ok(None); };
    let active = data.join("updates").join("active.json");
    let doc = match fs::File::open(active) {
        Ok(file) => {
            let mut doc = Vec::new();
            file.take(MAX_MANIFEST + 1).read_to_end(&mut doc)?;
            doc
        }
        Err(error) if error.kind() == io::ErrorKind::NotFound => return Ok(None),
        Err(error) => return Err(error.into()),
    };
    let (manifest, _) = verified_manifest(&doc, &Url::parse(url)?, public_key)?;
    if numeric_version(&manifest.version)? <= numeric_version(local)? {
        return Ok(None);
    }
    let launcher = verified_launcher(&release_dir(data, &manifest.version), &manifest)?;
    Ok(Some(launcher))
}

pub(crate) fn extract_release(input: fs::File, destination: &Path) -> Result<()> {
    let mut zip = zip::ZipArchive::new(input)?;
    ensure!(zip.len() <= 20_000, "release contains too many entries");
    let mut uncompressed = 0;
    for i in 0..zip.len() {
        let entry = zip.by_index(i)?;
        let path = entry.enclosed_name().context("unsafe release archive path")?;
        ensure!(!entry.is_symlink(), "symbolic links are not supported in a release");
        ensure!(path.components().all(|c| matches!(c, Component::Normal(x) if
            x.to_str().is_some_and(valid_component))), "unsafe release path");
        let target = destination.join(path);
        if entry.is_dir() {
            fs::create_dir_all(target)?;
            continue;
        }
        let size = entry.size();
        ensure!(size <= MAX_EXPANDED - uncompressed, "expanded update exceeds size limit");
        uncompressed += size;
        fs::create_dir_all(target.parent().context("release entry parent")?)?;
        let mut output = fs::OpenOptions::new().create_new(true).write(true).open(target)?;
        ensure!(io::copy(&mut entry.take(size + 1), &mut output)? == size, "release entry length differs");
    }
    Ok(())
}

pub fn check_and_stage(data: &Path, local: &str) -> Result<String> {
    let (Some(manifest_url), Some(public_key)) = (MANIFEST_URL, PUBLIC_KEY_SEC1_BASE64) else {
        return Ok("No update server is configured for this build.".into());
    };
    let manifest_url = Url::parse(manifest_url)?;
    ensure!(manifest_url.scheme() == "https" && manifest_url.has_host(), "invalid update manifest URL");
    let client = Client::builder().timeout(Duration::from_secs(75)).redirect(Policy::none()).build()?;
    let response = client.get(manifest_url.clone()).send()?.error_for_status()?;
    ensure!(response.status().is_success(), "unexpected update HTTP response");
    let mut document = Vec::new();
    response.take(MAX_MANIFEST + 1).read_to_end(&mut document)?;
    let (manifest, remote) = verified_manifest(&document, &manifest_url, public_key)?;
    if numeric_version(&manifest.version)? <= numeric_version(local)? {
        return Ok("You are on the current release.".into());
    }

    let stage = data.join("updates");
    fs::create_dir_all(&stage)?;
    let response = client.get(remote).send()?.error_for_status()?;
    ensure!(response.status().is_success(), "unexpected download HTTP response");
    let mut file = tempfile::NamedTempFile::new_in(&stage)?;
    copy_signed_archive(response, &mut file, &manifest, || Ok(()))?;
    file.as_file().sync_all()?;
    let release = release_dir(data, &manifest.version);
    let releases = release.parent().context("release root")?;
    fs::create_dir_all(releases)?;
    if !release.exists() {
        let unpack = tempfile::tempdir_in(releases)?;
        extract_release(file.reopen()?, unpack.path())?;
        let launcher = verified_launcher(unpack.path(), &manifest)?;
        let output = Command::new(&launcher).arg("--version")
            .current_dir(unpack.path()).stdin(Stdio::null()).output()?;
        ensure!(output.status.success() && String::from_utf8_lossy(&output.stdout).trim() == format!("gore {}", manifest.version),
            "downloaded launcher failed its version check");
        fs::rename(unpack.path(), &release)?;
    }
    verified_launcher(&release, &manifest)?;
    let mut pointer = tempfile::NamedTempFile::new_in(&stage)?;
    pointer.write_all(&document)?;
    pointer.as_file().sync_all()?;
    pointer.persist(stage.join("active.json"))?;
    Ok(format!("Gore Client {} is ready. Restart the launcher to use it.", manifest.version))
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn empty_channel_does_not_touch_disk() {
        let directory = tempfile::tempdir().unwrap();
        assert!(!configured());
        assert!(check_and_stage(directory.path(), "0.1.0").unwrap().contains("No update server"));
        assert_eq!(fs::read_dir(directory.path()).unwrap().count(), 0);
    }
    #[test]
    fn versions_are_ordered_numerically() {
        assert!(numeric_version("0.10.0").unwrap() > numeric_version("0.2.9").unwrap());
        assert!(numeric_version("1.0").is_err());
        assert!(numeric_version("../1.2.3").is_err());
    }
    #[test]
    fn rejects_windows_device_and_stream_names() {
        for bad in ["NUL.txt", "com1", "LPT9.txt", "jar:payload", "name.", "file ", ".."] {
            assert!(!valid_component(bad), "{bad}");
        }
        assert!(valid_component("Play Gore.cmd"));
        assert!(valid_component("Play Gore Client.cmd"));
    }
}
