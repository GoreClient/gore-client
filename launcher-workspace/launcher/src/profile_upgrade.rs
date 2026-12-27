//! One-time migration of the managed game profile. Never merge profiles or overwrite a file.
use anyhow::{Context, Result, ensure};
use std::{fs, io::ErrorKind, path::Path};

fn ordinary(path: &Path, directory: bool) -> Result<bool> {
    let meta = match fs::symlink_metadata(path) {
        Ok(meta) => meta,
        Err(e) if e.kind()==ErrorKind::NotFound => return Ok(false),
        Err(e) => return Err(e.into()),
    };
    #[cfg(windows)]
    {
        use std::os::windows::fs::MetadataExt;
        ensure!(meta.file_attributes() & 0x400 == 0, "Linked game folder or setting");
    }
    ensure!(!meta.is_symlink() && if directory {meta.is_dir()} else {meta.is_file()},
        "Unexpected profile entry");
    Ok(true)
}

fn adopt(base: &Path, old: &str, new: &str, directory: bool) -> Result<()> {
    let source=base.join(old);
    let target=base.join(new);
    if !ordinary(&target,directory)? && ordinary(&source,directory)? {
        fs::rename(&source,&target).with_context(||format!("Could not move {old} to {new}. Close Minecraft and retry."))?;
    }
    Ok(())
}

const CONFIGS: [&str;3]=["hud.properties","studio.properties","waypoints.tsv"];

/// Whether `migrate` would move anything.
fn pending(instances: &Path) -> Result<bool> {
    let game=instances.join("gore");
    if !ordinary(&game,true)? { return ordinary(&instances.join("wiped"),true); }
    let mut pairs=vec![(game.join("wiped-performance.properties"),game.join("gore-performance.properties"),false),
        (game.join("wiped-resourcepacks"),game.join("gore-resourcepacks"),true)];
    let config=game.join("config");
    if ordinary(&config,true)? {
        pairs.extend(CONFIGS.map(|s|(config.join(format!("wiped-{s}")),config.join(format!("gore-{s}")),false)));
    }
    for (old,new,directory) in pairs {
        if !ordinary(&new,directory)? && ordinary(&old,directory)? { return Ok(true); }
    }
    Ok(false)
}

pub(crate) fn migrate(data: &Path) -> Result<()> {
    let instances=data.join("instances");
    if !ordinary(data,true)? || !ordinary(&instances,true)? { return Ok(()); }
    // A running game holds the lock. Ask for it only when something still has the old name.
    if !pending(&instances)? { return Ok(()); }
    let lock=fs::OpenOptions::new().read(true).write(true).create(true).truncate(false)
        .open(data.join("launcher.lock"))?;
    lock.try_lock().context("Close the game before upgrading your Gore profile.")?;
    adopt(&instances,"wiped","gore",true)?;
    let game=instances.join("gore");
    if !ordinary(&game,true)? {return Ok(())}
    adopt(&game,"wiped-performance.properties","gore-performance.properties",false)?;
    adopt(&game,"wiped-resourcepacks","gore-resourcepacks",true)?;
    let config=game.join("config");
    if ordinary(&config,true)? {
        for suffix in CONFIGS {
            adopt(&config,&format!("wiped-{suffix}"),&format!("gore-{suffix}"),false)?;
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn upgrade_and_reopen() -> Result<()> {
        let t=tempfile::tempdir()?;
        let legacy=t.path().join("instances/wiped");
        let new=t.path().join("instances/gore");
        for path in ["saves/world/level.dat","wiped-resourcepacks/a.zip","config/wiped-hud.properties",
            "config/wiped-studio.properties","config/wiped-waypoints.tsv","config/gore-cosmetics.txt","wiped-performance.properties"] {
            let f=legacy.join(path);
            fs::create_dir_all(f.parent().unwrap())?;
            fs::write(f,path)?;
        }
        migrate(t.path())?;
        migrate(t.path())?;
        for path in ["saves/world/level.dat","wiped-resourcepacks/a.zip","config/wiped-hud.properties",
            "config/wiped-studio.properties","config/wiped-waypoints.tsv","config/gore-cosmetics.txt","wiped-performance.properties"] {
            assert_eq!(fs::read_to_string(new.join(path.replace("wiped-","gore-")))?,path);
        }
        fs::create_dir(&legacy)?;
        fs::write(legacy.join("other.txt"),"older profile")?;
        fs::write(new.join("config/wiped-studio.properties"),"legacy copy")?;
        migrate(t.path())?;
        assert!(legacy.join("other.txt").is_file());
        // The launcher must still open while a game holds the profile.
        let game=fs::OpenOptions::new().read(true).write(true).open(t.path().join("launcher.lock"))?;
        game.try_lock()?;
        migrate(t.path())?;
        fs::remove_file(new.join("config/gore-hud.properties"))?;
        fs::write(new.join("config/wiped-hud.properties"),"older")?;
        assert!(migrate(t.path()).is_err());
        drop(game);
        assert_eq!(fs::read_to_string(new.join("config/gore-studio.properties"))?,"config/wiped-studio.properties");
        assert_eq!(fs::read_to_string(new.join("config/wiped-studio.properties"))?,"legacy copy");
        Ok(())
    }
}
