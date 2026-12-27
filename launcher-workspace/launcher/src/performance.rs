use crate::{Launch, Optimization};
use anyhow::{Context, Result, ensure};
use serde::Deserialize;
use sha2::{Digest, Sha256};
use std::{
    collections::BTreeMap,
    fs::{self, File},
    io::{self, Write},
    path::{Path, PathBuf},
};

// Only the isolated friends delivery excludes Sarcio; developer builds are unchanged.
pub(crate) const BUNDLES_SARCIO: bool = !cfg!(feature = "gore-friends-managed");

pub(crate) const BUNDLES_LIGHTING_EVALUATION: bool = !cfg!(feature = "gore-friends-vendor-pylon");

#[cfg(feature = "gore-friends-vendor-pylon")]
const MODULE_PINS: &str = include_str!("../performance-modules-friends-no-lighting.json");
#[cfg(all(feature = "gore-friends-managed", not(feature = "gore-friends-vendor-pylon")))]
const MODULE_PINS: &str = include_str!("../performance-modules-friends.json");
#[cfg(not(feature = "gore-friends-managed"))]
const MODULE_PINS: &str = include_str!("../performance-modules.json");

/// The Vulkan engine, for both versions. It lies in the launcher so that the published file list stays as it is.
pub(crate) const VULKAN_NAME: &str = "gore-vulkan.jar";
pub(crate) const VULKAN: &[u8] = include_bytes!("../vulkan/gore-vulkan.jar");

/// Vulkan unless the player has chosen OpenGL in the game's video settings. The renderer asks for these before any mod
/// runs, so they have to come from here. Where Vulkan does not start, the engine goes back to OpenGL by itself.
pub(crate) fn vulkan_arguments(settings: &Path) -> &'static [&'static str] {
    let opengl = fs::read_to_string(settings)
        .is_ok_and(|text| text.lines().any(|line| line.trim() == "startup.vulkan=false"));
    if opengl {
        &["-Dgore.vulkan=false"]
    } else {
        &["-Dgore.vulkan=true", "-Dvelox.vignetteRing=true", "-Dvelox.shadedVignette=true"]
    }
}

pub struct Bundle {
    pub java: PathBuf,
    pub fastutil: PathBuf,
    pub mods: Vec<PathBuf>,
}

impl Bundle {
    pub fn open(
        launcher: &Path,
        celeritas: bool,
        #[cfg(all(windows, feature = "gore-friends-vendor-jbr"))] java: PathBuf,
        #[cfg(all(windows, feature = "gore-friends-vendor-pylon"))] pylon: &crate::vendor_pylon::Lease,
    ) -> Result<Self> {
        ensure!(
            cfg!(all(target_os = "windows", target_arch = "x86_64")),
            "a Performance bundle is available for Windows x86-64"
        );
        let root = launcher.join("performance");
        let locks: BTreeMap<&str, &str> =
            serde_json::from_str(include_str!("../performance-lock.json"))?;
        let renderer = "celeritas-gen2.jar";
        #[cfg(all(windows, feature = "gore-friends-vendor-pylon"))]
        {
            crate::vendor_pylon::deny_bundled(launcher)?;
            ensure!(locks.get(crate::vendor_pylon::JAR_NAME).copied() == Some(crate::vendor_pylon::JAR_SHA256),
                "publisher Pylon identity differs from the performance lock");
        }
        for (name, expected) in locks {
            // The publisher-fetched Pylon JAR is already verified and held.
            #[cfg(all(windows, feature = "gore-friends-vendor-pylon"))]
            if name == crate::vendor_pylon::JAR_NAME { continue; }
            // All runtime files, including Java core pins, are already verified and held.
            #[cfg(all(windows, feature = "gore-friends-vendor-jbr"))]
            if name.starts_with("java25/") { continue; }
            if name == renderer && !celeritas {
                continue;
            }
            verify(&root.join(name), expected)?;
        }
        #[cfg(all(windows, feature = "gore-friends-vendor-pylon"))]
        let mut mods = vec![pylon.jar()];
        #[cfg(not(all(windows, feature = "gore-friends-vendor-pylon")))]
        let mut mods = vec![root.join("pylon-0.2.8.jar")];
        if celeritas {
            mods.push(root.join(renderer));
        }
        Ok(Self {
            #[cfg(all(windows, feature = "gore-friends-vendor-jbr"))]
            java,
            #[cfg(not(all(windows, feature = "gore-friends-vendor-jbr")))]
            java: root.join("java25/bin/java.exe"),
            fastutil: root.join("fastutil-8.5.15.jar"),
            mods,
        })
    }
}

#[derive(Deserialize)]
struct Module<'a> {
    group: &'a str,
    file: &'a str,
    sha256: &'a str,
}

pub fn modules(
    bundle: &Path,
    disabled: &[Optimization],
    lighting: bool,
    windows_priority_boost: bool,
) -> Result<Vec<PathBuf>> {
    ensure!(BUNDLES_LIGHTING_EVALUATION || !lighting, "This release does not include the experimental lighting module");
    let root = bundle.join("performance/modules");
    let pins: Vec<Module<'_>> = serde_json::from_str(MODULE_PINS)?;
    pins.into_iter()
        .filter_map(|module| {
            let enabled = match module.group {
                "sarcio" => BUNDLES_SARCIO && !disabled.contains(&Optimization::Sarcio),
                "async-logger" => !disabled.contains(&Optimization::AsyncLogger),
                "dynamic-fps" => !disabled.contains(&Optimization::DynamicFps),
                "lighting-evaluation" => lighting,
                "windows-priority-boost" => windows_priority_boost,
                _ => return Some(Err(anyhow::anyhow!("unknown performance module group"))),
            };
            if !enabled {
                return None;
            }
            let path = root.join(module.file);
            Some(verify(&path, module.sha256).map(|()| path))
        })
        .collect()
}

pub fn seed_dynamic_fps(instance: &Path) -> Result<()> {
    let config = instance.join("config");
    let path = config.join("dynamic_fps.json");
    // Up to 0.1.20 the empty volume lists were filled with the mod's own: quieter in the background, silent when
    // minimised. Standing still for five minutes also meant 15 FPS. Correct the file unless the player changed it.
    let outdated = |found: &[u8]| {
        let plain = |text: &[u8]| text.iter().copied().filter(|b| *b != b'\r').collect::<Vec<u8>>();
        plain(found) == plain(include_bytes!("../dynamic-fps-before-0121.json"))
    };
    let replace = match fs::read(&path) {
        Ok(found) if outdated(&found) => true,
        Ok(_) => return Ok(()),
        Err(error) if error.kind() == io::ErrorKind::NotFound => false,
        Err(error) => return Err(error.into()),
    };
    fs::create_dir_all(&config)?;
    let mut file = tempfile::NamedTempFile::new_in(config)?;
    file.write_all(include_bytes!("../dynamic-fps.json"))?;
    if replace {
        file.persist(path)?;
        return Ok(());
    }
    match file.persist_noclobber(path) {
        Ok(_) => Ok(()),
        Err(error) if error.error.kind() == io::ErrorKind::AlreadyExists => Ok(()),
        Err(error) => Err(error.into()),
    }
}

pub fn apply_startup_options(root: &Path, launch: &mut Launch) -> Result<()> {
    let file = root.join("instances/gore/gore-performance.properties");
    let settings = match fs::read_to_string(&file) {
        Ok(settings) => settings,
        Err(error) if error.kind() == io::ErrorKind::NotFound => String::new(),
        Err(error) => return Err(error).with_context(|| format!("read {}", file.display())),
    };
    let contains = |entry: &str| settings.lines().any(|line| line.trim() == entry);
    for (entry, feature) in [
        ("startup.celeritas=false", Optimization::Celeritas),
        ("startup.sarcio=false", Optimization::Sarcio),
        ("startup.async-logger=false", Optimization::AsyncLogger),
        ("startup.dynamic-fps=false", Optimization::DynamicFps),
    ] {
        let excluded_from_bundle = feature == Optimization::Sarcio && !BUNDLES_SARCIO;
        if (excluded_from_bundle || contains(entry)) && !launch.disable_optimization.contains(&feature) {
            launch.disable_optimization.push(feature);
        }
    }
    if !launch
        .disable_optimization
        .contains(&Optimization::Celeritas)
    {
        launch.compact_vertices |= !contains("startup.compact-vertices=false");
        if contains("startup.frame-queue=true") {
            launch.frame_queue_limit.get_or_insert(2);
        }
    }
    launch.windows_priority_boost |= !contains("startup.windows-priority-boost=false");
    Ok(())
}

fn verify(path: &Path, expected: &str) -> Result<()> {
    let mut file = File::open(path).with_context(|| format!("locate {}", path.display()))?;
    let mut digest = Sha256::new();
    io::copy(&mut file, &mut digest)?;
    ensure!(
        format!("{:x}", digest.finalize()) == expected,
        "{} failed SHA-256 verification",
        path.display()
    );
    Ok(())
}

#[cfg(test)]
mod seed_tests {
    use super::*;

    #[test]
    fn vulkan_is_the_default_until_the_player_chooses_opengl() {
        let folder = tempfile::tempdir().unwrap();
        let path = folder.path().join("performance.properties");
        let first = |path: &Path| vulkan_arguments(path)[0];
        assert_eq!(first(&path), "-Dgore.vulkan=true");
        fs::write(&path, "hudBatching=false\r\nstartup.vulkan=false\r\n").unwrap();
        assert_eq!(vulkan_arguments(&path), ["-Dgore.vulkan=false"]);
        fs::write(&path, "startup.vulkan=true\n").unwrap();
        assert_eq!(first(&path), "-Dgore.vulkan=true");
        let mut jar = zip::ZipArchive::new(io::Cursor::new(VULKAN)).unwrap();
        for name in ["fabric.mod.json", "natives/gore_vk.dll", "natives/shaderc.dll", "META-INF/LICENSE-shaderc.txt"] {
            assert!(jar.by_name(name).unwrap().size() > 100, "{name}");
        }
    }

    #[test]
    fn background_settings_are_corrected_once_and_player_changes_kept() {
        let folder = tempfile::tempdir().unwrap();
        let path = folder.path().join("config/dynamic_fps.json");
        let new: &[u8] = include_bytes!("../dynamic-fps.json");
        seed_dynamic_fps(folder.path()).unwrap();
        assert_eq!(fs::read(&path).unwrap(), new);
        fs::write(&path, include_bytes!("../dynamic-fps-before-0121.json")).unwrap();
        seed_dynamic_fps(folder.path()).unwrap();
        assert_eq!(fs::read(&path).unwrap(), new);
        fs::write(&path, b"{\"enabled\":false}").unwrap();
        seed_dynamic_fps(folder.path()).unwrap();
        assert_eq!(fs::read(&path).unwrap(), b"{\"enabled\":false}");
        let parsed: serde_json::Value = serde_json::from_slice(new).unwrap();
        for state in ["unfocused", "invisible"] {
            assert_eq!(parsed["states"][state]["volume_multipliers"]["master"], 1.0);
        }
        assert_eq!(parsed["idle"]["timeout"], 0);
    }
}
