//! 1.7.10's private opt-in renderer roster. The caller holds the verified app,
//! launcher lock, and official publisher Pylon lease. No alternate providers.
use super::{custody, hash, preserve_bytes};
use anyhow::{Context, Result, ensure};
use std::{collections::BTreeSet, fs::{self, File}, io::{Cursor, Read, Write}, path::{Path, PathBuf}};
use tempfile::NamedTempFile;

pub(super) const FASTUTIL_SHA: &str = "cffeb6673bdf1e6e4377d684df2f55ac359cf5cf6df613e05e62deeea500936a";
pub(super) const FASTUTIL_LEN: u64 = 23_730_770;
const RENDERER: (&str, &str, usize) = ("gore-celeritas-1710.jar", "6fcb9b2ed6d0ebc9020f54bce3d8c486ef88818039cb724df58922e95e2dd671", 2_335_455);
const BRIDGE: (&str, &str, usize) = ("gore-pylon-abi-1710.jar", "c17a9e0f17a84a374b7fbcd4e0c1d6ec0a6e071a1b5da4063fef90cd7f5bcc98", 2_933);
const PYLON: (&str, &str, usize) = ("pylon-0.2.8.jar", "7bd7040f1e190c5c4abade7b7866330b29ee5ab8f3e3e98b6b5f8009e413ee41", 15_312_680);
const PYLON_NATIVE: [(&str,&str);4] = [
    ("windows/x64/org/lwjgl/lwjgl.dll","15b82b77f3a584b8df9e95899a908fb825cfac80a3ebd78ace0eb473a1069121"),
    ("windows/x64/org/lwjgl/openal/OpenAL.dll","ff0671cba224947ddfd5d338ebc1f8ce502be7aea5cbd599d46cd74473dea0e3"),
    ("windows/x64/org/lwjgl/opengl/lwjgl_opengl.dll","834013019ef4fc203243a7c1d4e0b8c2c49d134ce156780a6d2af424da49d2f1"),
    ("windows/x64/org/lwjgl/sdl/SDL3.dll","292406def58d7771919eeae8d55a79d1b42657c8e0176b0602eb97ee796786c9"),
];

pub(super) const NAMES: [&str; 5] = ["gore-client-1710.jar", PYLON.0, BRIDGE.0, RENDERER.0, crate::performance::VULKAN_NAME];
pub(super) const EXCLUDE: [&str; 4] = [
    "org.lwjgl.lwjgl:lwjgl:2.9.4+legacyfabric.15",
    "org.lwjgl.lwjgl:lwjgl_util:2.9.4+legacyfabric.15",
    "org.lwjgl.lwjgl:lwjgl-platform:2.9.4+legacyfabric.15",
    "it.unimi.dsi:fastutil:8.5.9",
];
pub(super) const EXCLUDE_NATIVE: [&str; 2] = ["lwjgl-windows-amd64.dll", "OpenAL-amd64.dll"];

pub(super) struct Preview {
    pub(super) fastutil: PathBuf,
    pylon: Vec<u8>,
    renderer: &'static [u8],
    bridge: &'static [u8],
    // Also pin the exact signed in-place library while copying retained dependencies.
    _fastutil: File,
}

#[cfg(feature = "gore-1710-celeritas-preview")]
impl Preview {
    pub(super) fn verify(verified_bundle: &Path, pylon: &crate::vendor_pylon::Lease) -> Result<Self> {
        ensure!(crate::vendor_pylon::JAR_NAME == PYLON.0 && crate::vendor_pylon::JAR_SHA256 == PYLON.1,
            "legacy renderer Pylon pin differs from official vendor pin");
        let renderer = include_bytes!("../../1710-preview/celeritas-stage04.jar");
        let bridge = include_bytes!("../../1710-preview/pylon-abi-stage04.jar");
        ensure!(renderer.len()==RENDERER.2 && hash(renderer)==RENDERER.1
            && bridge.len()==BRIDGE.2 && hash(bridge)==BRIDGE.1, "unreviewed embedded 1.7.10 renderer");
        let mut runtime = Vec::with_capacity(PYLON.2);
        custody::held_file(&pylon.jar())?.take(PYLON.2 as u64+1).read_to_end(&mut runtime)?;
        ensure!(runtime.len()==PYLON.2 && hash(&runtime)==PYLON.1, "unverified publisher Pylon bytes");
        let mut zip = zip::ZipArchive::new(Cursor::new(&runtime))?;
        for (name,digest) in PYLON_NATIVE {
            let mut member = zip.by_name(name)?;
            ensure!(member.is_file() && member.size()>0 && member.size()<16*1024*1024, "wrong Pylon x64 native member");
            let mut bytes = Vec::with_capacity(member.size() as usize);
            (&mut member).take(16*1024*1024).read_to_end(&mut bytes)?;
            ensure!(hash(&bytes)==digest, "Pylon x64 native digest changed");
        }
        drop(zip);
        let fastutil = verified_bundle.join("performance").join("fastutil-8.5.15.jar");
        let hold = preserve_bytes(&fastutil, FASTUTIL_SHA, FASTUTIL_LEN)?;
        Ok(Self { fastutil, pylon: runtime, renderer, bridge, _fastutil: hold })
    }
}

struct Mod<'a> { name: &'static str, digest: &'a str, bytes: &'a [u8] }

pub(super) fn roster(
    folder: &Path, preview: &Preview, legacy: &[u8], legacy_pin: &str,
) -> Result<Vec<File>> {
    let vulkan = hash(crate::performance::VULKAN); // part of this signed program, like the two before it
    commit_roster(folder, &[
        Mod { name: "gore-client-1710.jar", digest: legacy_pin, bytes: legacy },
        Mod { name: PYLON.0, digest: PYLON.1, bytes: &preview.pylon },
        Mod { name: BRIDGE.0, digest: BRIDGE.1, bytes: preview.bridge },
        Mod { name: RENDERER.0, digest: RENDERER.1, bytes: preview.renderer },
        Mod { name: crate::performance::VULKAN_NAME, digest: &vulkan, bytes: crate::performance::VULKAN },
    ])
}

fn commit_roster(folder: &Path, planned: &[Mod<'_>]) -> Result<Vec<File>> {
    ensure!(planned.len()==NAMES.len(), "wrong legacy performance roster");
    let _ancestors = custody::hold_chain(folder)?;
    let outside_mod_discovery = folder.parent().context("managed game folder missing")?;
    let mut names = BTreeSet::new();
    for m in planned {
        ensure!(names.insert(m.name) && !m.bytes.is_empty() && hash(m.bytes)==m.digest, "unreviewed performance mod bytes");
    }
    let mut present = BTreeSet::new();
    let mut holds = Vec::new();
    // An unknown item, alias, hardlink or invalid digest refuses before any write.
    // Only the names below belong to Gore. Never approve or delete another version of one.
    for e in fs::read_dir(folder)? {
        let e = e?;
        let name = e.file_name();
        if super::set_aside_leftover(&e.path())? { continue; }
        let m = planned.iter().find(|m| name == std::ffi::OsStr::new(m.name))
            .context("unexpected 1.7.10 Performance file. Nothing was replaced; select Standard.")?;
        ensure!(present.insert(m.name), "duplicate managed mod");
        match preserve_bytes(&e.path(), m.digest, m.bytes.len() as u64) {
            Ok(hold) => holds.push(hold),
            // A Gore update can change any of these. Keep the earlier copy outside
            // loader discovery (never deleted, never run) and stage the current one.
            Err(_) => {
                let meta = fs::symlink_metadata(e.path())?;
                ensure!(meta.is_file() && !super::reject_alias(&meta), "unexpected 1.7.10 Performance file");
                let recovery = tempfile::Builder::new().prefix("recovered-").tempdir_in(outside_mod_discovery)?;
                fs::rename(e.path(), recovery.path().join(&name))?;
                let _ = recovery.keep();
                present.remove(m.name);
            }
        }
    }
    for m in planned {
        if present.contains(m.name) { continue; }
        let mut incoming = NamedTempFile::new_in(outside_mod_discovery)?;
        incoming.write_all(m.bytes)?;
        incoming.as_file().sync_all()?;
        let target = folder.join(m.name);
        incoming.persist_noclobber(&target)?;
        holds.push(preserve_bytes(&target, m.digest, m.bytes.len() as u64)?);
    }
    let actual = fs::read_dir(folder)?.map(|e| e.map(|e| e.file_name())).collect::<std::io::Result<BTreeSet<_>>>()?;
    let expected = names.into_iter().map(std::ffi::OsString::from).collect::<BTreeSet<_>>();
    ensure!(actual==expected && holds.len()==NAMES.len(), "unmanaged 1.7.10 Performance mod discovery refused");
    Ok(holds)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn unexpected_roster_entry_is_never_written_or_migrated() -> Result<()> {
        let fixture=tempfile::tempdir()?;
        let dir=fixture.path().join("mods");
        fs::create_dir(&dir)?;
        let bad=dir.join("user-mod.jar");
        fs::write(&bad,b"test unknown")?;
        let data=b"harmless QA fixture";
        let sum=hash(data);
        let planned=["a.jar","b.jar","c.jar","d.jar","e.jar"].map(|name| Mod{name,digest:&sum,bytes:data});
        assert!(commit_roster(&dir,&planned).is_err());
        assert_eq!(fs::read(&bad)?,b"test unknown");
        assert_eq!(fs::read_dir(&dir)?.count(),1);
        Ok(())
    }
    #[test]
    fn pinned_roster_cold_warm_and_mismatch() -> Result<()> {
        let fixture=tempfile::tempdir()?;
        let dir=fixture.path().join("mods");
        fs::create_dir(&dir)?;
        let data=b"harmless QA fixture";
        let sum=hash(data);
        let planned=["a.jar","b.jar","c.jar","d.jar","e.jar"].map(|name| Mod{name,digest:&sum,bytes:data});
        assert_eq!(commit_roster(&dir,&planned)?.len(),5);
        assert_eq!(commit_roster(&dir,&planned)?.len(),5);
        fs::write(dir.join("d.jar"),b"test mismatch")?;
        fs::write(dir.join("other.jar"),b"not ours")?;
        assert!(commit_roster(&dir,&planned).is_err());
        assert_eq!(fs::read(dir.join("other.jar"))?,b"not ours");
        Ok(())
    }
    #[test]
    fn a_player_mod_left_by_an_interrupted_game_does_not_stop_the_next_start() -> Result<()> {
        let fixture=tempfile::tempdir()?;
        let dir=fixture.path().join("mods");
        fs::create_dir(&dir)?;
        let data=b"harmless QA fixture";
        let sum=hash(data);
        let planned=NAMES.map(|name| Mod{name,digest:&sum,bytes:data});
        assert_eq!(commit_roster(&dir,&planned)?.len(),5);
        fs::write(dir.join("gore-once-Ab12Cd.jar"),b"player mod")?;
        assert_eq!(commit_roster(&dir,&planned)?.len(),5);
        assert_eq!(fs::read_dir(&dir)?.count(),5);
        let kept=fs::read_dir(fixture.path())?.filter_map(|e|e.ok())
            .find(|e|e.file_name().to_string_lossy().starts_with("recovered-")).context("kept copy")?;
        assert_eq!(fs::read(kept.path().join("gore-once-Ab12Cd.jar"))?,b"player mod");
        fs::write(dir.join("gore-once-toolong1.jar"),b"unknown")?;
        assert!(commit_roster(&dir,&planned).is_err());
        assert!(dir.join("gore-once-toolong1.jar").exists());
        Ok(())
    }
    #[test]
    fn updated_gore_mod_replaces_earlier_copy_without_deleting_it() -> Result<()> {
        let fixture=tempfile::tempdir()?;
        let dir=fixture.path().join("mods");
        fs::create_dir(&dir)?;
        let data=b"harmless QA fixture";
        let sum=hash(data);
        let names=NAMES;
        let planned=names.map(|name| Mod{name,digest:&sum,bytes:data});
        for name in names { fs::write(dir.join(name),format!("earlier {name}"))?; }
        let holds=commit_roster(&dir,&planned)?;
        assert_eq!(holds.len(),5);
        drop(holds);
        let mut kept=Vec::new();
        for e in fs::read_dir(fixture.path())? {
            let e=e?;
            if !e.file_name().to_string_lossy().starts_with("recovered-") {continue}
            for file in fs::read_dir(e.path())? { kept.push(fs::read_to_string(file?.path())?); }
        }
        kept.sort();
        let mut expected=names.map(|name| format!("earlier {name}"));
        expected.sort();
        assert_eq!(kept,expected);
        for name in names { assert_eq!(fs::read(dir.join(name))?,data); }
        Ok(())
    }
}
