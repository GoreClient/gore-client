use crate::download::{Artifact, FetchBatch, check_sum, fetch, relative};
use anyhow::{Context, Result, ensure};
use reqwest::blocking::Client;
use serde::{Deserialize, de::DeserializeOwned};
use std::{
    collections::{BTreeMap, HashSet},
    env,
    ffi::OsString,
    fs::{self, File},
    io::{self, BufReader},
    path::{Path, PathBuf},
    time::Instant,
};


#[cfg(all(windows, feature = "gore-future-1710"))]
pub(crate) mod gore1710;

pub const VERSION: &str = "1.8.9";
const META_SHA1: &str = "d546f1707a3f2b7d034eece5ea2e311eda875787";

#[derive(Clone, Copy, Eq, PartialEq)]
pub enum Mode {
    Play,
    Demo,
    Benchmark,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct Metadata {
    id: String,
    minecraft_arguments: String,
    asset_index: IdentifiedArtifact,
    downloads: GameDownloads,
    libraries: Vec<Library>,
}

#[derive(Deserialize)]
struct GameDownloads {
    client: Artifact,
}

#[derive(Deserialize)]
struct IdentifiedArtifact {
    id: String,
    #[serde(flatten)]
    download: Artifact,
}

#[derive(Deserialize)]
struct Library {
    name: String,
    downloads: LibraryDownloads,
    #[serde(default)]
    rules: Vec<Rule>,
    #[serde(default)]
    natives: BTreeMap<String, String>,
    #[serde(default)]
    extract: Extract,
}

#[derive(Deserialize, Default)]
struct Extract {
    #[serde(default)]
    exclude: Vec<String>,
}

#[derive(Deserialize)]
struct LibraryDownloads {
    artifact: Option<Artifact>,
    #[serde(default)]
    classifiers: BTreeMap<String, Artifact>,
}

#[derive(Deserialize)]
struct Rule {
    action: Action,
    os: Option<OsRule>,
}

#[derive(Deserialize, PartialEq)]
#[serde(rename_all = "lowercase")]
enum Action {
    Allow,
    Disallow,
}

#[derive(Deserialize)]
struct OsRule {
    name: String,
}

#[derive(Deserialize)]
struct AssetIndex {
    #[serde(default, rename = "virtual")]
    virtual_tree: bool,
    #[serde(default)]
    map_to_resources: bool,
    objects: BTreeMap<String, Asset>,
}

#[derive(Deserialize)]
struct Asset {
    hash: String,
    size: u64,
}

#[derive(Deserialize)]
struct Loader {
    main_class: String,
    jvm_arguments: Vec<String>,
    libraries: Vec<LoaderLibrary>,
}

#[derive(Deserialize)]
struct LoaderLibrary {
    name: String,
    #[serde(flatten)]
    artifact: Artifact,
}

fn fabric_profile() -> Result<Loader> {
    Ok(serde_json::from_str(include_str!("../ornithe.json"))?)
}

#[cfg(all(windows, feature = "gore-bootstrap-owner-release", feature = "gore-future-1710"))]
pub(crate) fn fabric_jvm_arguments() -> Result<Vec<String>> {
    Ok(fabric_profile()?.jvm_arguments)
}

pub struct Installation {
    pub instance: PathBuf,
    pub assets: PathBuf,
    pub asset_index: String,
    pub main_class: String,
    pub extra_jvm_arguments: Vec<String>,
    pub classpath: OsString,
    pub game_arguments: String,
    native_archives: Vec<(PathBuf, Vec<String>)>,
}

impl Installation {
    pub fn use_pylon(&mut self, root: &Path, fastutil: PathBuf) -> Result<()> {
        let libraries = root.join("libraries");
        let lwjgl = libraries.join("org/lwjgl");
        let stock_fastutil = libraries.join("it/unimi/dsi/fastutil");
        self.classpath = env::join_paths(
            std::iter::once(fastutil)
                .chain(env::split_paths(&self.classpath).filter(|path| {
                    !path.starts_with(&lwjgl) && !path.starts_with(&stock_fastutil)
                })),
        )?;
        self.native_archives
            .retain(|(path, _)| !path.starts_with(&lwjgl));
        Ok(())
    }

    /// Java 25 flags for the stock LWJGL 2 classpath, the same ones the 1.7.10 route uses.
    pub fn stock_lwjgl_arguments(natives: &Path) -> [OsString; 2] {
        let mut path = OsString::from("-Dorg.lwjgl.librarypath=");
        path.push(natives);
        [path, "--add-opens=java.base/java.nio=ALL-UNNAMED".into()]
    }

    pub fn stage_natives(&self, root: &Path) -> Result<tempfile::TempDir> {
        let started = Instant::now();
        let natives = tempfile::Builder::new()
            .prefix("natives-")
            .tempdir_in(root)?;
        for (archive, exclude) in &self.native_archives {
            extract_native(archive, natives.path(), exclude)?;
        }
        eprintln!(
            "event=natives_ready elapsed_ms={}",
            started.elapsed().as_millis()
        );
        Ok(natives)
    }
}

fn json<T: DeserializeOwned>(path: &Path) -> Result<T> {
    // serde_json consumes a reader byte by byte. Keep streaming without a syscall per byte.
    let reader = BufReader::with_capacity(64 * 1024, File::open(path)?);
    serde_json::from_reader(reader).with_context(|| format!("read {}", path.display()))
}

impl Library {
    fn applies(&self) -> bool {
        self.rules
            .iter()
            .rev()
            .find(|rule| rule.os.as_ref().is_none_or(|os| os.name == env::consts::OS))
            .map_or(self.rules.is_empty(), |rule| rule.action == Action::Allow)
    }
}

fn library_path(directory: &Path, artifact: &Artifact) -> Result<PathBuf> {
    Ok(directory.join(relative(
        artifact.path.as_deref().context("missing library path")?,
    )?))
}

pub fn install(client: &Client, root: &Path, modded: bool, mode: Mode) -> Result<Installation> {
    let os = env::consts::OS;
    ensure!(
        matches!(os, "windows" | "linux") && env::consts::ARCH == "x86_64",
        "Gore targets Windows and Linux x86-64"
    );
    let version_dir = root.join("versions").join(VERSION);
    let metadata_path = version_dir.join("1.8.9.json");
    fetch(
        client,
        &Artifact {
            url: format!("https://piston-meta.mojang.com/v1/packages/{META_SHA1}/1.8.9.json"),
            sum: META_SHA1.to_owned(),
            size: None,
            path: None,
        },
        &metadata_path,
    )?;
    let metadata: Metadata = json(&metadata_path)?;
    ensure!(metadata.id == VERSION, "unexpected Minecraft version");

    let profile = match (modded, mode) {
        (_, Mode::Benchmark) => "gore-benchmark",
        (true, Mode::Demo) => "gore-demo",
        (true, Mode::Play) => "gore",
        (false, Mode::Demo) => "vanilla-demo",
        (false, Mode::Play) => "vanilla",
    };
    let instance = if mode == Mode::Benchmark {
        let runs = root.join("benchmarks");
        fs::create_dir_all(&runs)?;
        tempfile::Builder::new()
            .prefix("demo-")
            .tempdir_in(runs)?
            .keep()
    } else {
        let instance = root.join("instances").join(profile);
        fs::create_dir_all(&instance)?;
        instance
    };
    let libraries = root.join("libraries");
    let assets = root.join("assets");
    let client_jar = version_dir.join("1.8.9.jar");
    // Always load through Knot: on Java 25 the vanilla baseline needs Pylon, which is a loader mod.
    // `modded` only selects the instance folder.
    let loader = fabric_profile()?;
    let index_path = assets
        .join("indexes")
        .join(format!("{}.json", metadata.asset_index.id));
    let mut downloads = vec![
        (metadata.downloads.client, client_jar.clone()),
        (metadata.asset_index.download, index_path.clone()),
    ];
    let mut classpath = Vec::new();
    let mut native_archives = Vec::new();
    let overrides: HashSet<_> = loader
        .libraries
        .iter()
        .filter_map(|library| library.name.rsplit_once(':').map(|(id, _)| id))
        .collect();
    for library in metadata.libraries.into_iter().filter(Library::applies) {
        if library
            .name
            .rsplit_once(':')
            .is_some_and(|(id, _)| overrides.contains(id))
        {
            continue;
        }
        if let Some(artifact) = library.downloads.artifact {
            let path = library_path(&libraries, &artifact)?;
            classpath.push(path.clone());
            downloads.push((artifact, path));
        }
        if let Some(classifier) = library.natives.get(os) {
            let classifier = classifier.replace("${arch}", "64");
            let artifact = library
                .downloads
                .classifiers
                .get(&classifier)
                .with_context(|| format!("missing {classifier} for {}", library.name))?;
            let path = library_path(&libraries, artifact)?;
            native_archives.push((path.clone(), library.extract.exclude));
            downloads.push((artifact.clone(), path));
        }
    }
    let mut loader_paths = Vec::new();
    for library in &loader.libraries {
        let artifact = &library.artifact;
        let path = library_path(&libraries, artifact)?;
        loader_paths.push(path.clone());
        downloads.push((artifact.clone(), path));
    }
    // Knot's dependencies come first. Game libraries may expose older versions.
    loader_paths.append(&mut classpath);
    let mut classpath = loader_paths;

    let artifact_start = Instant::now();
    let batch = FetchBatch::new(client)?;
    let fetched = batch.fetch_all(&downloads)?;
    let artifact_ms = artifact_start.elapsed().as_millis();
    let asset_start = Instant::now();
    // Only trust the index after the artifact stage has verified it.
    let objects = asset_downloads(&assets, json(&index_path)?)?;
    let asset_fetched = batch.fetch_all(&objects)?;
    classpath.push(client_jar);
    eprintln!(
        "event=verified profile={profile} downloaded_artifacts={fetched} downloaded_assets={asset_fetched} artifact_ms={artifact_ms} asset_ms={}",
        asset_start.elapsed().as_millis()
    );
    Ok(Installation {
        instance,
        native_archives,
        assets,
        asset_index: metadata.asset_index.id,
        classpath: env::join_paths(classpath)?,
        main_class: loader.main_class,
        extra_jvm_arguments: loader.jvm_arguments,
        game_arguments: metadata.minecraft_arguments,
    })
}

fn asset_downloads(assets: &Path, index: AssetIndex) -> Result<Vec<(Artifact, PathBuf)>> {
    ensure!(
        !index.virtual_tree && !index.map_to_resources,
        "unexpected legacy asset mode for 1.8.9"
    );
    let mut hashes = HashSet::new();
    let mut downloads = Vec::new();
    for asset in index.objects.into_values() {
        check_sum(&asset.hash, 40)?;
        if hashes.insert(asset.hash.clone()) {
            let key = format!("{}/{}", &asset.hash[..2], asset.hash);
            downloads.push((
                Artifact {
                    url: format!("https://resources.download.minecraft.net/{key}"),
                    sum: asset.hash,
                    size: Some(asset.size),
                    path: None,
                },
                assets.join("objects").join(key),
            ));
        }
    }
    Ok(downloads)
}

fn extract_native(archive: &Path, natives: &Path, exclude: &[String]) -> Result<()> {
    let mut archive = zip::ZipArchive::new(File::open(archive)?)?;
    for index in 0..archive.len() {
        let mut entry = archive.by_index(index)?;
        if !entry.is_file()
            || exclude
                .iter()
                .any(|prefix| entry.name().starts_with(prefix))
        {
            continue;
        }
        let relative_path = relative(entry.name())?;
        let destination = natives.join(relative_path);
        fs::create_dir_all(
            destination
                .parent()
                .context("native entry has no directory")?,
        )?;
        io::copy(&mut entry, &mut File::create(destination)?)?;
    }
    Ok(())
}
