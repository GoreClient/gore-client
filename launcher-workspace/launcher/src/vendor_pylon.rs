//! Exact publisher-owned Pylon for the configured friends launch only.
use anyhow::{Context, Result, bail, ensure};
use reqwest::{StatusCode, Url, blocking::{Client, Response}, header, redirect::Policy};
use sha2::{Digest, Sha256};
use std::{
    fs::{File, OpenOptions},
    io::{self, Read, Write},
    os::windows::fs::OpenOptionsExt,
    path::{Path, PathBuf},
    time::Duration,
};
use windows_sys::Win32::Storage::FileSystem::FILE_FLAG_OPEN_REPARSE_POINT;

// Uses the same Windows helpers that hold files and folders open.
mod custody {
    include!("vendor_jbr_windows.inc.rs");
}

pub(crate) const JAR_NAME: &str = "pylon-0.2.8.jar";
pub(crate) const JAR_SHA256: &str = "7bd7040f1e190c5c4abade7b7866330b29ee5ab8f3e3e98b6b5f8009e413ee41";
const JAR_BYTES: u64 = 15_312_680;
const PUBLISHER: &str = "https://github.com/notdevcody/pylon/releases/download/v0.2.8/pylon-0.2.8.jar";
const CDN_HOST: &str = "release-assets.githubusercontent.com";
const CDN_PATH: &str = "/github-production-release-asset/1344828001/27198add-4fab-4619-bcd5-8177f4764cce";
const SLOT: &str = "pylon-0.2.8-7bd7040f1e190c5c";

fn redirect_target(location: &str) -> Result<Url> {
    // GitHub generates short-lived query tokens. Pin everything else to the
    // specific asset observed on the immutable release. Do not log the URL.
    ensure!(location.len() <= 8192 && location.starts_with("https://"), "invalid Pylon publisher redirect");
    let url = Url::parse(location).map_err(|_| anyhow::anyhow!("invalid Pylon publisher redirect"))?;
    ensure!(
        url.scheme() == "https" && url.host_str() == Some(CDN_HOST)
            && url.username().is_empty() && url.password().is_none() && url.port().is_none()
            && url.path() == CDN_PATH && url.fragment().is_none()
            && url.query().is_some_and(|query| !query.is_empty()),
        "Pylon publisher redirect did not select the immutable approved asset"
    );
    Ok(url)
}

fn response() -> Result<Response> {
    let client = Client::builder().https_only(true).no_proxy().redirect(Policy::none())
        .connect_timeout(Duration::from_secs(10)).timeout(Duration::from_secs(90)).build()?;
    let read = |url: Url| -> Result<Response> {
        let resp = client.get(url.clone()).header(header::ACCEPT_ENCODING, "identity").send()
            .map_err(reqwest::Error::without_url)?;
        ensure!(resp.url() == &url, "Pylon publisher endpoint changed");
        Ok(resp)
    };
    let first = read(Url::parse(PUBLISHER)?)?;
    let found = match first.status() {
        StatusCode::OK => first,
        StatusCode::FOUND => {
            let location = first.headers().get(header::LOCATION)
                .and_then(|value| value.to_str().ok()).context("Pylon publisher redirect has no valid target")?;
            let target = redirect_target(location)?;
            drop(first);
            read(target)?
        }
        _ => bail!("Pylon publisher did not return the immutable release"),
    };
    ensure!(found.status() == StatusCode::OK && found.content_length() == Some(JAR_BYTES),
        "incorrect official Pylon release HTTP status or byte count");
    ensure!(found.headers().get(header::CONTENT_ENCODING).is_none_or(|value| value.as_bytes() == b"identity"),
        "unexpected Pylon release content encoding");
    Ok(found)
}

fn verify(path: &Path) -> Result<File> {
    let mut file = custody::held_file(path)?;
    ensure!(file.metadata()?.len() == JAR_BYTES, "cached publisher Pylon JAR length differs");
    let mut hasher = Sha256::new();
    ensure!(io::copy(&mut (&mut file).take(JAR_BYTES + 1), &mut hasher)? == JAR_BYTES
        && format!("{:x}", hasher.finalize()) == JAR_SHA256, "official Pylon JAR SHA-256 verification failed");
    Ok(file)
}

fn stage_new(slot: &Path, dst: &Path, fill: impl FnOnce(&Path) -> Result<()>) -> Result<()> {
    let scratch = tempfile::Builder::new().prefix("incoming-pylon-").tempdir_in(slot)?;
    let ancestor = custody::held_dir(scratch.path())?;
    let incoming = scratch.path().join(JAR_NAME);
    fill(&incoming)?;
    // Authenticate the actual local bytes before and after the create-new commit.
    drop(verify(&incoming)?);
    custody::move_new_slot(&incoming, dst)?;
    drop(ancestor);
    Ok(())
}

fn download_publisher(incoming: &Path) -> Result<()> {
    eprintln!("event=vendor_pylon_download bytes={JAR_BYTES}");
    {
        let resp = response().context("Could not fetch the immutable Pylon release from its publisher")?;
        let mut writer = OpenOptions::new().write(true).create_new(true).share_mode(0)
            .custom_flags(FILE_FLAG_OPEN_REPARSE_POINT).open(incoming)?;
        ensure!(io::copy(&mut resp.take(JAR_BYTES + 1), &mut writer)? == JAR_BYTES,
            "incomplete or oversized official Pylon release");
        writer.flush()?;
        writer.sync_all()?;
    }
    Ok(())
}

pub(crate) fn deny_bundled(bundle: &Path) -> Result<()> {
    ensure!(!custody::present(&bundle.join("performance").join(JAR_NAME))?,
        "This Gore package unexpectedly contains a rehosted Pylon JAR; use the vendor-direct release");
    Ok(())
}

/// Hold the exact signed-release-selected JAR and its ancestor directories throughout Play.
pub(crate) struct Lease {
    jar: PathBuf,
    _holds: Vec<File>,
}
impl Lease {
    pub(crate) fn jar(&self) -> PathBuf { self.jar.clone() }
}

pub(crate) fn acquire(data: &Path) -> Result<Lease> {
    let known = crate::user_mods::managed_profile(&custody::local_app_data()?, data);
    let holds = custody::hold_chain(&known).context("verify the managed local application folder")?;
    ensure!(dunce::canonicalize(&known)? == data, "vendor Pylon requires a managed Gore profile");
    acquire_from(&known, holds, download_publisher)
}

/// Command-line tools (install, demo, benchmark, trial) may use any data folder. Its ancestors are
/// held and every file is verified exactly like the managed profile. Player launches use `acquire`.
pub(crate) fn acquire_local(data: &Path) -> Result<Lease> {
    acquire_from(data, custody::hold_chain(data).context("verify the local data folder")?, download_publisher)
}

#[cfg(feature = "gore-1710-stage04-private-qa")]
pub(crate) fn acquire_1710_qa_cached(data: &Path) -> Result<Lease> {
    let known = crate::user_mods::managed_profile(&custody::local_app_data()?, data);
    let holds = custody::hold_chain(&known).context("verify the managed local application folder")?;
    ensure!(dunce::canonicalize(&known)? == data, "private 1.7.10 runtime requires a managed Gore profile");
    ensure!(custody::present(&known.join("runtime-vendor-pylon-v1").join(SLOT).join(JAR_NAME))?, "private 1.7.10 cache is not prewarmed; no download was attempted");
    acquire_from(&known, holds, |_| anyhow::bail!("private 1.7.10 QA never provisions runtime files from the network"))
}

fn acquire_from(known: &Path, mut holds: Vec<File>, fill: impl FnOnce(&Path) -> Result<()>) -> Result<Lease> {
    let store = known.join("runtime-vendor-pylon-v1");
    holds.push(custody::create_dir(&store)?);
    let lock = OpenOptions::new().read(true).write(true).create(true).truncate(false).share_mode(0)
        .custom_flags(FILE_FLAG_OPEN_REPARSE_POINT).open(store.join("vendor.lock"))?;
    custody::ordinary(&lock, false)?;
    holds.push(lock);
    let slot = store.join(SLOT);
    holds.push(custody::create_dir(&slot)?);
    let jar = slot.join(JAR_NAME);
    if !custody::present(&jar)? { stage_new(&slot, &jar, fill)?; }
    // Never silently overwrite an existing corrupt or untrusted installation.
    holds.push(verify(&jar).context("publisher Pylon cache did not verify; Play stopped without replacing the cache")?);
    Ok(Lease { jar, _holds: holds })
}

#[cfg(test)]
pub(crate) fn acquire_fixture(data: &Path, fill: impl FnOnce(&Path) -> Result<()>) -> Result<Lease> {
    acquire_from(data, custody::hold_chain(data)?, fill)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_the_observed_immutable_asset_redirect_is_allowed() {
        let good = format!("https://{CDN_HOST}{CDN_PATH}?token=synthetic-fixture");
        assert_eq!(redirect_target(&good).unwrap().path(), CDN_PATH);
        for other in [
            good.replace("https://", "http://"),
            good.replace(&format!("https://{CDN_HOST}"), "https://another.example.invalid"),
            good.replace(CDN_PATH, "/github-production-release-asset/1344828001/other"),
            format!("https://{CDN_HOST}:444{CDN_PATH}?token=fixture"),
            format!("https://not-owner@{CDN_HOST}{CDN_PATH}?token=fixture"),
            format!("https://{CDN_HOST}{CDN_PATH}"),
            format!("{good}#fragment"),
            format!("{CDN_PATH}?token=fixture"),
            format!("https://{CDN_HOST}{CDN_PATH}?{}", "a".repeat(8192)),
        ] {
            assert!(redirect_target(&other).is_err());
        }
    }

    #[test]
    fn stale_bundled_pylon_is_refused_without_network() {
        let fixture = tempfile::tempdir().unwrap();
        assert!(deny_bundled(fixture.path()).is_ok());
        std::fs::create_dir(fixture.path().join("performance")).unwrap();
        std::fs::write(fixture.path().join("performance").join(JAR_NAME), b"inert QA file").unwrap();
        assert!(deny_bundled(fixture.path()).is_err());
    }
}
