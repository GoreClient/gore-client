//! Individually opted-in publisher Packs import for Gore's Ornithe 1.8.9 profile.
use anyhow::{Context, Result, ensure};
use reqwest::{StatusCode, blocking::Client, header, redirect::Policy};
use sha2::{Digest, Sha256, Sha512};
use std::{
    fs::{self, File}, io::{self, Read, Write}, path::{Path, PathBuf}, time::Duration,
};

const URL: &str = "https://cdn.modrinth.com/data/luIt8aWe/versions/3ef8DMot/packs-1.2.0%2Bornithe-1.8.9.jar";
const PUBLISHER_SHA512: &str = "a642180d648d307a96e66cfb3f5a7b80ab34c962921c202b0a9a6ea61eecddd376010f01b0793bda41ef3180e54ed3eb402595b868828ec593db734b6fada9ec";
const IMPORT_PIN: crate::user_mods::ImportPin = crate::user_mods::OFFICIAL_PACKS;
pub(crate) const BUILT_IN: bool = cfg!(feature = "gore-built-in-packs");
pub(crate) fn built_in_for(line: crate::user_mods::GameLine) -> bool {
    BUILT_IN && line == crate::user_mods::GameLine::Ornithe189
}
#[cfg(feature = "gore-built-in-packs")]
#[cfg(test)]
const EMBEDDED_PACKS: &[u8] = include_bytes!("../vendor/packs-1.2.0+ornithe-1.8.9.jar");
const OSL: &str = "ornithe-standard-libraries-0.22.2.jar";
const OSL_BYTES: u64 = 5_386_281;
const OSL_SHA256: &str = "02d55f63cd767be27c35682de3271b25aeb0af701b8b3b23d0f03a0ac9ed619f";
const INITIAL_PRIVACY: &[u8] = b"{\"showIconsOnOthers\":false,\"sharePack\":false}\n";
const AUTH_PROPERTY: &str = "-Dpacks.authFile=";
const PACKS_KEY: &[u8] = b"key_key.packs.open:";
const PACKS_UNBOUND: &[u8] = b"key_key.packs.open:0";
const MAX_OPTIONS: u64 = 1024 * 1024;

fn verified_bytes(source: impl Read) -> Result<Vec<u8>> {
    let mut bytes = Vec::with_capacity(IMPORT_PIN.bytes as usize);
    source.take(IMPORT_PIN.bytes + 1).read_to_end(&mut bytes)?;
    ensure!(bytes.len() as u64 == IMPORT_PIN.bytes, "official Packs download had the wrong length");
    ensure!(format!("{:x}", Sha512::digest(&bytes)) == PUBLISHER_SHA512 &&
        format!("{:x}", Sha256::digest(&bytes)) == IMPORT_PIN.sha256,
        "official Packs download did not match the published file");
    Ok(bytes)
}

/// Invoke only after an explicit Install official Packs action; run on the owned worker.
/// This does not start the game or grant permission to load any custom mods.
pub(crate) fn install(data: &Path) -> Result<String> {
    let http = Client::builder().https_only(true).no_proxy().redirect(Policy::none())
        .connect_timeout(Duration::from_secs(10)).timeout(Duration::from_secs(45)).build()?;
    let response = http.get(URL).header(header::ACCEPT_ENCODING, "identity")
        .header(header::USER_AGENT, "GoreClient-OfficialPacks/1")
        .send().context("Could not download official Packs from Modrinth")?;
    ensure!(response.status() == StatusCode::OK && response.url().as_str() == URL,
        "Modrinth did not return the pinned official Packs release");
    ensure!(response.content_length().is_none_or(|n| n == IMPORT_PIN.bytes),
        "Modrinth returned the wrong official Packs length");
    ensure!(response.headers().get(header::CONTENT_ENCODING).is_none_or(|v| v.as_bytes() == b"identity"),
        "unexpected official Packs download encoding");
    let bytes = verified_bytes(response)?;
    let temp = tempfile::Builder::new().prefix("gore-official-packs-").tempdir()?;
    let source = temp.path().join("packs-1.2.0+ornithe-1.8.9.jar");
    {
        let mut file = fs::OpenOptions::new().create_new(true).write(true).open(&source)?;
        file.write_all(&bytes)?;
        file.sync_all()?;
    }
    // The importer verifies the pinned bytes and id from its staged handle and never overwrites.
    crate::user_mods::import_with_pin(data, &source, IMPORT_PIN)
}

/// Release-owned optional module. The two staged read handles outlive Java.
pub(crate) struct BundledPacks {
    _files: [File; 2],
    _dir: tempfile::TempDir,
}

fn owned_read(path: &Path) -> Result<File> {
    let mut options = File::options();
    options.read(true);
    #[cfg(windows)]
    {
        use std::os::windows::fs::OpenOptionsExt;
        options.custom_flags(0x0020_0000).share_mode(1);
    }
    let file = options.open(path)?;
    let md = file.metadata()?;
    ensure!(ordinary(&md) && md.is_file(), "Packs library is not an ordinary file");
    Ok(file)
}

fn pin_blob(file: &File, len: u64, expected: &str) -> Result<()> {
    ensure!(file.metadata()?.len() == len, "Packs library length changed");
    let mut sha = Sha256::new();
    ensure!(io::copy(&mut file.take(len + 1), &mut sha)? == len
        && format!("{:x}", sha.finalize()) == expected, "Packs library digest changed");
    Ok(())
}

fn write_managed(path: &Path, data: &[u8], expected: &str) -> Result<File> {
    let mut out = File::options().write(true).create_new(true).open(path)?;
    out.write_all(data)?;
    out.sync_all()?;
    drop(out);
    let held = owned_read(path)?;
    pin_blob(&held, data.len() as u64, expected)?;
    Ok(held)
}

#[cfg(feature = "gore-built-in-packs")]
pub(crate) fn stage_bundled(data: &Path, bundle: &Path, extra: &mut Vec<PathBuf>) -> Result<BundledPacks> {
    let bytes = verified_bytes(crate::game_files::PACKS.read()?).context("Built-in Packs failed its pinned publisher verification")?;
    safe_dir(data)?;
    ensure_osl(bundle, extra)?;
    let original_osl = bundle.join("performance").join("modules").join(OSL);
    let slot = extra.iter().position(|p| *p == original_osl).context("Missing approved Ornithe libraries")?;
    let mut source = owned_read(&original_osl)?;
    let mut library = Vec::with_capacity(OSL_BYTES as usize);
    (&mut source).take(OSL_BYTES + 1).read_to_end(&mut library)?;
    ensure!(library.len() as u64 == OSL_BYTES &&
        format!("{:x}", Sha256::digest(&library)) == OSL_SHA256, "Bundled Ornithe libraries changed");
    let dir = tempfile::Builder::new().prefix("gore-runtime-packs-").tempdir_in(data)?;
    let packs = dir.path().join("packs-1.2.0+ornithe-1.8.9.jar");
    let osl = dir.path().join(OSL);
    let hold_packs = write_managed(&packs, &bytes, IMPORT_PIN.sha256)?;
    let hold_osl = write_managed(&osl, &library, OSL_SHA256)?;
    extra[slot] = osl;
    extra.push(packs);
    Ok(BundledPacks { _files: [hold_packs, hold_osl], _dir: dir })
}

#[cfg(not(feature = "gore-built-in-packs"))]
pub(crate) fn stage_bundled(_data: &Path, _bundle: &Path, _extra: &mut Vec<PathBuf>) -> Result<BundledPacks> {
    anyhow::bail!("Built-in Packs is not present in this build")
}

fn ordinary(meta: &fs::Metadata) -> bool {
    if meta.is_symlink() { return false; }
    #[cfg(windows)]
    {
        use std::os::windows::fs::MetadataExt;
        if meta.file_attributes() & 0x400 != 0 { return false; } // junctions/reparse points
    }
    true
}

fn metadata(path: &Path) -> Result<Option<fs::Metadata>> {
    match fs::symlink_metadata(path) {
        Ok(meta) => Ok(Some(meta)),
        Err(error) if error.kind() == io::ErrorKind::NotFound => Ok(None),
        Err(error) => Err(error.into()),
    }
}

fn safe_dir(path: &Path) -> Result<()> {
    let md = fs::symlink_metadata(path)?;
    ensure!(ordinary(&md) && md.is_dir() && dunce::canonicalize(path)? == path,
        "Packs requires an ordinary Gore profile folder");
    Ok(())
}

fn child_dir(parent: &Path, name: &str) -> Result<PathBuf> {
    safe_dir(parent)?;
    let path = parent.join(name);
    match fs::create_dir(&path) {
        Ok(()) => {}
        Err(e) if e.kind() == io::ErrorKind::AlreadyExists => {}
        Err(e) => return Err(e.into()),
    }
    safe_dir(&path)?;
    Ok(path)
}

#[derive(serde::Deserialize)]
#[serde(rename_all = "camelCase")]
struct ExistingPrivacy {
    #[serde(rename = "showIconsOnOthers")]
    _show_icons: bool,
    #[serde(rename = "sharePack")]
    _share_pack: bool,
}

fn preserve_existing_settings(path: &Path) -> Result<bool> {
    let Some(md) = metadata(path)? else { return Ok(false); };
    const MAX_SETTINGS: u64 = 1024 * 1024;
    ensure!(ordinary(&md) && md.is_file() && md.len() <= MAX_SETTINGS, "Packs settings are not a small ordinary file");
    let mut options = fs::OpenOptions::new();
    options.read(true);
    #[cfg(windows)]
    {
        use std::os::windows::fs::OpenOptionsExt;
        // Open the object itself without following a last-component reparse point; share read only.
        options.custom_flags(0x0020_0000).share_mode(1);
    }
    let file = options.open(path)?;
    let held = file.metadata()?;
    ensure!(ordinary(&held) && held.is_file() && held.len() <= MAX_SETTINGS, "Packs settings changed");
    let mut raw = Vec::new();
    file.take(MAX_SETTINGS + 1).read_to_end(&mut raw)?;
    ensure!(raw.len() as u64 <= MAX_SETTINGS &&
        serde_json::from_slice::<ExistingPrivacy>(&raw).is_ok(),
        "Existing Packs settings do not fully specify privacy. Official mod not loaded; Clean Play is available.");
    // Never rewrite previous preferences or seed upstream's permissive fallback over a corrupt file.
    Ok(true)
}

fn seed_privacy(packs: &Path) -> Result<()> {
    let settings = packs.join("settings.json");
    if preserve_existing_settings(&settings)? { return Ok(()); }
    let mut file = tempfile::NamedTempFile::new_in(packs)?;
    file.write_all(INITIAL_PRIVACY)?;
    file.as_file().sync_all()?;
    match file.persist_noclobber(&settings) {
        Ok(_) => Ok(()),
        Err(error) if error.error.kind() == io::ErrorKind::AlreadyExists => {
            ensure!(preserve_existing_settings(&settings)?, "Packs settings changed during preparation");
            Ok(())
        }
        Err(error) => Err(error.into()),
    }
}

/// Vanilla GameOptions uses key_ + binding name. Unbound is code 0.
/// Preserve every physical byte of existing preferences and never replace an explicit Packs binding.
fn first_packs_key_suffix(raw: &[u8]) -> Result<Option<Vec<u8>>> {
    ensure!(!raw.contains(&0), "unsupported Minecraft options file");
    let mut present = false;
    let content = raw.strip_prefix(b"\xef\xbb\xbf").unwrap_or(raw);
    for line in content.split(|&b| b == b'\n') {
        if let Some(value) = line.strip_prefix(PACKS_KEY) {
            let value = std::str::from_utf8(value)?.trim_end_matches('\r');
            ensure!(value.parse::<i32>().is_ok(), "malformed existing Packs shortcut; no control was changed");
            present = true;
        }
    }
    if present { return Ok(None); }
    let newline: &[u8] = if raw.windows(2).any(|pair| pair == b"\r\n") { b"\r\n" } else { b"\n" };
    let mut add = Vec::with_capacity(PACKS_UNBOUND.len() + 4);
    if !raw.is_empty() && !raw.ends_with(b"\n") {
        if raw.ends_with(b"\r") { add.push(b'\n'); } else { add.extend_from_slice(newline); }
    }
    add.extend_from_slice(PACKS_UNBOUND);
    add.extend_from_slice(newline);
    Ok(Some(add))
}

fn seed_packs_shortcut(instance: &Path) -> Result<()> {
    let options_file = instance.join("options.txt");
    if metadata(&options_file)?.is_none() {
        let mut fresh = tempfile::NamedTempFile::new_in(instance)?;
        fresh.write_all(b"key_key.packs.open:0\n")?;
        fresh.as_file().sync_all()?;
        match fresh.persist_noclobber(&options_file) {
            Ok(_) => return Ok(()),
            Err(e) if e.error.kind() == io::ErrorKind::AlreadyExists => {}
            Err(e) => return Err(e.into()),
        }
    }
    let md = fs::symlink_metadata(&options_file)?;
    ensure!(ordinary(&md) && md.is_file() && md.len() <= MAX_OPTIONS, "invalid Minecraft options file");
    // Append-only access denies concurrent opens on Windows while checking and emitting one key.
    let mut options = fs::OpenOptions::new();
    options.read(true).append(true);
    #[cfg(windows)]
    {
        use std::os::windows::fs::OpenOptionsExt;
        options.custom_flags(0x0020_0000).share_mode(0);
    }
    let mut file = options.open(&options_file)?;
    let held = file.metadata()?;
    ensure!(ordinary(&held) && held.is_file() && held.len() <= MAX_OPTIONS,
        "Minecraft options changed while checking the Packs shortcut");
    let mut raw = Vec::new();
    (&mut file).take(MAX_OPTIONS + 1).read_to_end(&mut raw)?;
    ensure!(raw.len() as u64 <= MAX_OPTIONS, "Minecraft options file is too large");
    if let Some(add) = first_packs_key_suffix(&raw)? {
        file.write_all(&add)?;
        file.sync_all()?;
    }
    Ok(())
}

/// Invoke only for a staged digest-verified official copy during that Play's opt-in.
/// The publisher mod supports packs.authFile and may store sessions if the player links in game.
/// The launcher handles only this pathname, never the contents of any account or token file.
pub(crate) fn prepare_launch(data: &Path, instance: &Path, jvm_args: &mut Vec<String>) -> Result<()> {
    safe_dir(data)?;
    let instances = data.join("instances");
    let expected = instances.join("gore");
    ensure!(instance == expected.as_path(), "Official Packs is available only in the Gore 1.8.9 profile");
    safe_dir(&instances)?;
    safe_dir(instance)?;
    ensure!(!jvm_args.iter().any(|arg| arg == "-Dpacks.authFile" || arg.starts_with(AUTH_PROPERTY)),
        "refusing to reuse an existing Packs authentication-file override");

    let packs = child_dir(instance, "packs")?;
    // Upstream would migrate an old instance file even with the per-user override.
    // Check existence only. Never read, copy, delete, or migrate any old credentials.
    ensure!(metadata(&packs.join("auth.json"))?.is_none(),
        "Old Packs sign-in data exists. Clean Play is available; this launch will not migrate it automatically.");
    let publisher_state = child_dir(data, "publisher-state")?;
    let packs_state = child_dir(&publisher_state, "packs-1.8.9")?;
    // Ensure that upstream's writable-user-store check cannot silently fall back to the instance
    // path under ordinary conditions. This throwaway probe never opens a credential file.
    drop(tempfile::NamedTempFile::new_in(&packs_state).context("Packs account directory is not writable")?);
    let account_path = packs_state.join("session.json");
    if let Some(md) = metadata(&account_path)? {
        ensure!(ordinary(&md) && md.is_file(), "Packs sign-in location is not an ordinary file");
    }
    let path = account_path.to_str().context("Gore profile path cannot be represented for Packs")?;
    seed_privacy(&packs)?;
    seed_packs_shortcut(instance).context(
        "Could not safely initialize the first Packs shortcut. No existing control was replaced.",
    )?;
    jvm_args.push(format!("{AUTH_PROPERTY}{path}"));
    Ok(())
}

/// Reuse the approved 1.8.9 OSL artifact independently of the Dynamic FPS choice.
pub(crate) fn ensure_osl(bundle: &Path, extra_mods: &mut Vec<PathBuf>) -> Result<()> {
    let wanted = bundle.join("performance").join("modules").join(OSL);
    let mut present = false;
    for path in extra_mods.iter() {
        if path.file_name().and_then(|leaf| leaf.to_str()).is_some_and(|leaf| leaf.eq_ignore_ascii_case(OSL)) {
            ensure!(!present && path == &wanted, "different or duplicate Ornithe Standard Libraries file was selected");
            present = true;
        }
    }
    let md = fs::symlink_metadata(&wanted).context("Official Packs needs bundled Ornithe Standard Libraries 0.22.2")?;
    ensure!(ordinary(&md) && md.is_file() && md.len() == OSL_BYTES, "bundled Ornithe Standard Libraries length differs");
    let mut file = File::open(&wanted)?;
    let mut digest = Sha256::new();
    ensure!(io::copy(&mut (&mut file).take(OSL_BYTES + 1), &mut digest)? == OSL_BYTES &&
        format!("{:x}", digest.finalize()) == OSL_SHA256,
        "bundled Ornithe Standard Libraries failed the approved SHA-256 check");
    if !present { extra_mods.push(wanted); }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn verified_copy_rejects_truncated_oversized_and_same_size_substitutes() {
        assert!(verified_bytes(&b"short"[..]).is_err());
        assert!(verified_bytes(&vec![0u8; IMPORT_PIN.bytes as usize + 1][..]).is_err());
        assert!(verified_bytes(&vec![0u8; IMPORT_PIN.bytes as usize][..]).is_err());
        if let Some(p) = std::env::var_os("GORE_QA_OFFICIAL_PACKS_JAR") {
            assert_eq!(verified_bytes(File::open(p).unwrap()).unwrap().len(), IMPORT_PIN.bytes as usize);
        }
    }


    #[test]
    #[cfg(feature = "gore-built-in-packs")]
    fn embedded_official_packs_is_the_pinned_public_binary() {
        assert_eq!(verified_bytes(EMBEDDED_PACKS).unwrap().len(), IMPORT_PIN.bytes as usize);
        assert!(built_in_for(crate::user_mods::GameLine::Ornithe189));
        assert!(!built_in_for(crate::user_mods::GameLine::Ornithe1710));
    }

    #[test]
    #[cfg(feature = "gore-built-in-packs")]
    fn bundled_snapshot_holds_exactly_one_packs_and_one_osl() -> Result<()> {
        let approved = PathBuf::from(std::env::var_os("GORE_QA_BUNDLED_OSL").context("OSL test input missing")?);
        let temp = tempfile::tempdir()?;
        let data = dunce::canonicalize(temp.path())?;
        let bundle = data.join("app");
        fs::create_dir_all(bundle.join("performance/modules"))?;
        let target = bundle.join("performance/modules").join(OSL);
        fs::copy(&approved, &target)?;
        let mut extra = vec![target.clone()];
        let snap = stage_bundled(&data, &bundle, &mut extra)?;
        assert_eq!(extra.len(),2);
        assert_ne!(extra[0], target);
        assert_eq!(extra[0].file_name().unwrap(),OSL);
        assert_eq!(fs::read(&extra[1])?,EMBEDDED_PACKS);
        assert_eq!(format!("{:x}", Sha256::digest(fs::read(&extra[0])?)),OSL_SHA256);
        let paths = extra.clone();
        drop(snap);
        assert!(paths.iter().all(|p| !p.exists()));
        Ok(())
    }

    #[test]
    fn packs_shortcut_only_initializes_an_absent_default() {
        assert_eq!(first_packs_key_suffix(b"").unwrap().unwrap(), b"key_key.packs.open:0\n");
        assert_eq!(first_packs_key_suffix(b"fov:0.5\r\ninvertY:false").unwrap().unwrap(),
            b"\r\nkey_key.packs.open:0\r\n");
        assert_eq!(first_packs_key_suffix(b"key_key.jump:57\n").unwrap().unwrap(), b"key_key.packs.open:0\n");
        // The existing explicit B and other explicit choices are never overridden.
        for old in [&b"key_key.packs.open:48"[..], &b"key_key.packs.open:24\r\n"[..], &b"key_key.packs.open:0\n"[..]] {
            assert_eq!(first_packs_key_suffix(old).unwrap(), None);
        }
        assert!(first_packs_key_suffix(b"key_key.packs.open:b").is_err());
        let root = tempfile::tempdir().unwrap();
        let original = b"key_key.jump:57\r\nresourcePacks:[\"texture.zip\"]\r\n";
        let file = root.path().join("options.txt");
        fs::write(&file, original).unwrap();
        seed_packs_shortcut(root.path()).unwrap();
        let updated = fs::read(&file).unwrap();
        assert!(updated.starts_with(original));
        assert!(updated.ends_with(b"key_key.packs.open:0\r\n"));
        seed_packs_shortcut(root.path()).unwrap();
        assert_eq!(fs::read(&file).unwrap(), updated);
    }

    #[test]
    fn fresh_privacy_existing_choice_and_legacy_account_boundary() {
        let tmp = tempfile::tempdir().unwrap();
        let data = dunce::canonicalize(tmp.path()).unwrap();
        let instance = data.join("instances").join("gore");
        fs::create_dir_all(&instance).unwrap();
        let mut arguments = Vec::new();
        prepare_launch(&data, &instance, &mut arguments).unwrap();
        assert_eq!(fs::read(instance.join("packs/settings.json")).unwrap(), INITIAL_PRIVACY);
        assert_eq!(fs::read(instance.join("options.txt")).unwrap(), b"key_key.packs.open:0\n");
        assert_eq!(arguments.len(), 1);
        assert!(arguments[0].starts_with(AUTH_PROPERTY));
        assert!(metadata(&data.join("publisher-state/packs-1.8.9/session.json")).unwrap().is_none());
        let explicit = b"{\"sharePack\":true,\"showIconsOnOthers\":false}\n";
        fs::write(instance.join("packs/settings.json"), explicit).unwrap();
        prepare_launch(&data, &instance, &mut Vec::new()).unwrap();
        assert_eq!(fs::read(instance.join("packs/settings.json")).unwrap(), explicit);
        let malformed = b"{ broken";
        fs::write(instance.join("packs/settings.json"), malformed).unwrap();
        assert!(prepare_launch(&data, &instance, &mut Vec::new()).is_err());
        assert_eq!(fs::read(instance.join("packs/settings.json")).unwrap(), malformed);
        let partial = b"{\"sharePack\":true}\n";
        fs::write(instance.join("packs/settings.json"), partial).unwrap();
        assert!(prepare_launch(&data, &instance, &mut Vec::new()).is_err());
        assert_eq!(fs::read(instance.join("packs/settings.json")).unwrap(), partial);
        fs::write(instance.join("packs/settings.json"), explicit).unwrap();
        let legacy = instance.join("packs/auth.json");
        fs::write(&legacy, b"this is a synthetic fixture, not account data").unwrap();
        assert!(prepare_launch(&data, &instance, &mut Vec::new()).is_err());
        assert_eq!(fs::read(&legacy).unwrap(), b"this is a synthetic fixture, not account data");
        assert!(prepare_launch(&data, &instance, &mut arguments).is_err());
    }
}
