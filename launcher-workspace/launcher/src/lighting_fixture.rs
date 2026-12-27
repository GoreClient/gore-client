//! Verification for disposable, explicitly prepared lighting trials.
use anyhow::{Context, Result, ensure};
use serde::Deserialize;
use sha2::{Digest, Sha256};
use std::{
    collections::BTreeMap,
    fs, io,
    path::{Component, Path, PathBuf},
};

#[derive(Deserialize)]
struct Manifest {
    format: u32,
    source: PathBuf,
    files: Vec<Entry>,
}

#[derive(Deserialize)]
struct Entry {
    path: PathBuf,
    sha256: String,
    bytes: u64,
}

fn plain_metadata(path: &Path) -> Result<fs::Metadata> {
    let meta = fs::symlink_metadata(path)
        .with_context(|| format!("inspect fixture path {}", path.display()))?;
    ensure!(
        !meta.file_type().is_symlink(),
        "lighting fixture contains a symbolic link"
    );
    #[cfg(windows)]
    {
        use std::os::windows::fs::MetadataExt;
        ensure!(
            meta.file_attributes() & 0x400 == 0,
            "lighting fixture contains a reparse point"
        );
    }
    Ok(meta)
}

fn plain_ancestors(root: &Path, path: &Path) -> Result<()> {
    let relative = path
        .strip_prefix(root)
        .context("lighting fixture must be inside benchmark-evidence")?;
    ensure!(
        relative
            .components()
            .all(|c| matches!(c, Component::Normal(_))),
        "invalid fixture path"
    );
    let mut current = root.to_path_buf();
    ensure!(
        plain_metadata(&current)?.is_dir(),
        "fixture root is not a directory"
    );
    for component in relative.components() {
        current.push(component.as_os_str());
        ensure!(
            plain_metadata(&current)?.is_dir(),
            "fixture path is not a directory"
        );
    }
    Ok(())
}

fn collect_files(base: &Path, dir: &Path, files: &mut BTreeMap<PathBuf, u64>) -> Result<()> {
    ensure!(
        plain_metadata(dir)?.is_dir(),
        "fixture save path is not a directory"
    );
    for entry in fs::read_dir(dir)? {
        let path = entry?.path();
        let meta = plain_metadata(&path)?;
        if meta.is_dir() {
            collect_files(base, &path, files)?;
        } else {
            ensure!(meta.is_file(), "non-regular file in lighting fixture");
            files.insert(path.strip_prefix(base)?.to_path_buf(), meta.len());
        }
    }
    Ok(())
}

/// A marker is written only after the fixture-copy tool completes. Refuse ordinary
/// saves, reused trial instances, unmanifested files, changed bytes and link paths.
/// This is a safety guard, not an authentication mechanism or a proof against
/// concurrent external mutation of the filesystem.
pub fn verify(data: &Path, instance: &Path) -> Result<()> {
    let benchmark = data.join("benchmark-evidence");
    let root = dunce::canonicalize(&benchmark).context("locate benchmark-evidence")?;
    ensure!(
        root.starts_with(data) && plain_metadata(&benchmark)?.is_dir(),
        "invalid benchmark root"
    );
    let instance = dunce::canonicalize(instance).context("locate lighting trial")?;
    plain_ancestors(&root, &instance)?;
    ensure!(
        instance != root,
        "lighting requires a separate trial instance"
    );
    ensure!(
        !instance.join("trial-events.csv").exists(),
        "lighting trial has already been used"
    );
    let marker = instance.join("gore-lighting-fixture.json");
    let meta =
        plain_metadata(&marker).context("prepare the fixture with tools/new-lighting-trial.ps1")?;
    ensure!(
        meta.is_file() && meta.len() <= 16 * 1024 * 1024,
        "invalid lighting fixture manifest"
    );
    let manifest: Manifest = serde_json::from_reader(fs::File::open(marker)?)?;
    ensure!(
        manifest.format == 1,
        "unsupported lighting fixture manifest format"
    );
    let source =
        dunce::canonicalize(&manifest.source).context("locate original benchmark fixture")?;
    plain_ancestors(&root, &source)?;
    ensure!(
        source != root && !source.starts_with(&instance) && !instance.starts_with(&source),
        "lighting fixture is not separate from its source"
    );
    let mut actual = BTreeMap::new();
    let options = instance.join("options.txt");
    let options_meta = plain_metadata(&options)?;
    ensure!(options_meta.is_file(), "fixture options must be a file");
    actual.insert(PathBuf::from("options.txt"), options_meta.len());
    collect_files(&instance, &instance.join("saves"), &mut actual)?;
    ensure!(
        actual.contains_key(Path::new("saves/Gore_Benchmark/level.dat")),
        "fixture needs Gore_Benchmark level.dat"
    );
    ensure!(
        manifest.files.len() == actual.len(),
        "lighting fixture file count changed"
    );
    for entry in manifest.files {
        ensure!(
            entry
                .path
                .components()
                .all(|c| matches!(c, Component::Normal(_))),
            "invalid manifest path"
        );
        ensure!(
            entry.path == Path::new("options.txt")
                || entry.path.starts_with("saves/Gore_Benchmark"),
            "unexpected fixture file"
        );
        ensure!(
            actual.remove(&entry.path) == Some(entry.bytes),
            "fixture file missing, duplicate or size changed"
        );
        let path = instance.join(&entry.path);
        ensure!(
            plain_metadata(&path)?.is_file(),
            "fixture file is not regular"
        );
        let mut hash = Sha256::new();
        io::copy(&mut fs::File::open(path)?, &mut hash)?;
        ensure!(
            format!("{:x}", hash.finalize()) == entry.sha256,
            "fixture digest changed: {}",
            entry.path.display()
        );
    }
    ensure!(actual.is_empty(), "unmanifested fixture files");
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn fixture_guard_rejects_changed_reused_and_unmanifested_saves() -> Result<()> {
        let temp = tempfile::tempdir()?;
        let data = dunce::canonicalize(temp.path())?;
        let root = data.join("benchmark-evidence");
        let source = root.join("source");
        let trial = root.join("trial");
        fs::create_dir_all(&source)?;
        fs::create_dir_all(trial.join("saves/Gore_Benchmark"))?;
        let paths = ["options.txt", "saves/Gore_Benchmark/level.dat"];
        let entries: Vec<_> = paths.iter().map(|path| {
            let content = b"fixture bytes";
            fs::write(trial.join(path), content).unwrap();
            json!({"path":path,"bytes":content.len(),"sha256":format!("{:x}",Sha256::digest(content))})
        }).collect();
        fs::write(
            trial.join("gore-lighting-fixture.json"),
            serde_json::to_vec(&json!({"format":1,"source":source,"files":entries}))?,
        )?;
        assert!(verify(&data, &trial).is_ok());
        fs::write(
            trial.join("saves/Gore_Benchmark/level.dat"),
            b"changed bytes",
        )?;
        assert!(verify(&data, &trial).is_err());
        fs::write(
            trial.join("saves/Gore_Benchmark/level.dat"),
            b"fixture bytes",
        )?;
        fs::write(trial.join("saves/Gore_Benchmark/untracked.dat"), b"extra")?;
        assert!(verify(&data, &trial).is_err());
        fs::remove_file(trial.join("saves/Gore_Benchmark/untracked.dat"))?;
        fs::write(trial.join("trial-events.csv"), b"used")?;
        assert!(verify(&data, &trial).is_err());
        assert!(verify(&data, &source).is_err());
        Ok(())
    }
}
