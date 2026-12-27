//! Read-only search and explicit per-release import. Never auto-launch downloads.
use crate::user_mods::{self, GameLine};
use anyhow::{Context, Result, ensure};
use reqwest::{blocking::Client, redirect::Policy};
use serde::Deserialize;
use sha2::{Digest, Sha512};
use std::{io::Read, path::Path, time::Duration};

#[derive(Clone, Deserialize)]
pub(super) struct Hit {
    pub slug: String,
    pub icon_url: Option<String>,
    pub project_id: String,
    pub title: String,
    pub author: String,
    pub description: String,
    pub downloads: u64,
}
#[derive(Deserialize)]
struct Results {
    hits: Vec<Hit>,
}
#[derive(Deserialize)]
struct Dependency {
    project_id: Option<String>,
    version_id: Option<String>,
    dependency_type: String,
}
#[derive(Deserialize)]
struct Release {
    #[serde(default)]
    dependencies: Vec<Dependency>,
    id: String,
    project_id: String,
    game_versions: Vec<String>,
    loaders: Vec<String>,
    files: Vec<Artifact>,
    version_type: String,
}
#[derive(Deserialize)]
struct Artifact {
    url: String,
    filename: String,
    primary: bool,
    size: u64,
    hashes: Hashes,
}
#[derive(Deserialize)]
struct Hashes {
    sha512: String,
}
fn client() -> Result<Client> {
    Ok(Client::builder()
        .https_only(true)
        .redirect(Policy::none())
        .user_agent(concat!("GoreClient/", env!("CARGO_PKG_VERSION"), " (goreclient.com)"))
        .connect_timeout(Duration::from_secs(8))
        .timeout(Duration::from_secs(35))
        .build()?)
}
fn query<T: serde::de::DeserializeOwned>(
    http: &Client,
    path: &str,
    fields: &[(&str, &str)],
) -> Result<T> {
    let r = http
        .get(format!("https://api.modrinth.com/v2/{path}"))
        .query(fields)
        .send()?
        .error_for_status()?;
    Ok(serde_json::from_reader(r.take(4 * 1024 * 1024))?)
}
fn id(s: &str) -> bool {
    (1..=32).contains(&s.len()) && s.bytes().all(|b| b.is_ascii_alphanumeric())
}
pub(super) fn search(
    line: GameLine,
    text: &str,
    category: &str,
    sort: &str,
) -> Result<Vec<Hit>> {
    search_for(line,text,category,sort,false)
}

pub(super) fn search_for(
    line: GameLine,
    text: &str,
    category: &str,
    sort: &str,
    forge: bool,
) -> Result<Vec<Hit>> {
    ensure!(!forge || line == GameLine::Ornithe189, "ForgeCompat requires 1.8.9");
    let mut facets = serde_json::json!([
        ["project_type:mod"],
        [if forge { "categories:forge" } else { "categories:ornithe" }],
        [format!("versions:{}", line.version())],
        ["client_side:required", "client_side:optional"]
    ]);
    if !category.is_empty() {
        facets
            .as_array_mut()
            .unwrap()
            .push(serde_json::json!([format!("categories:{category}")]));
    }
    let http = client()?;
    let mut rows = Vec::new();
    for offset in ["0", "100", "200"] {
        let page: Results = query(
            &http,
            "search",
            &[
                ("facets", &facets.to_string()),
                ("query", text),
                ("index", sort),
                ("limit", "100"),
                ("offset", offset),
            ],
        )?;
        let last = page.hits.len() < 100;
        rows.extend(page.hits.into_iter().filter(|p| {
            id(&p.project_id)
                && !matches!(p.project_id.as_str(), "6CCeZxnF" | "NKspqYSQ")
                && !(forge && p.project_id=="luIt8aWe")
                && !matches!(
                    p.slug.as_str(),
                    "asynclogger"
                        | "windows-priority-boost"
                        | "pylon"
                        | "osl"
                        | "celeritas"
                        | "sarcio"
                        | "dynamic-fps"
                        | "slipstream"
                        | "wayland-fix"
                        | "legacy-optifabric"
                        | "legacy-fabric-api"
                )
        }));
        if last {
            break;
        }
    }
    Ok(rows)
}
pub(super) fn icons(
    ctx: eframe::egui::Context,
    jobs: Vec<(String, String)>,
    tx: std::sync::mpsc::Sender<(String, eframe::egui::ColorImage)>,
) {
    let Ok(http) = client() else { return };
    for (key, url) in jobs {
        if !url.starts_with(&format!("https://cdn.modrinth.com/data/{key}/")) {
            continue;
        }
        let decode = || -> Result<_> {
            let mut b = Vec::new();
            http.get(url)
                .timeout(Duration::from_secs(5))
                .send()?
                .error_for_status()?
                .take(256 * 1024 + 1)
                .read_to_end(&mut b)?;
            ensure!(b.len() <= 256 * 1024, "Large icon");
            let reader = image::ImageReader::new(std::io::Cursor::new(&b)).with_guessed_format()?;
            let (w, h) = reader.into_dimensions()?;
            ensure!(
                (1..=512).contains(&w) && (1..=512).contains(&h),
                "Large icon"
            );
            let pixels = image::load_from_memory(&b)?.thumbnail(96, 96).to_rgba8();
            Ok(eframe::egui::ColorImage::from_rgba_unmultiplied(
                [pixels.width() as usize, pixels.height() as usize],
                pixels.as_raw(),
            ))
        };
        if let Ok(icon) = decode() {
            if tx.send((key, icon)).is_err() {
                return;
            }
            ctx.request_repaint();
        }
    }
}
pub(super) fn install(data: &Path, line: GameLine, project: &str) -> Result<String> {
    ensure!(id(project), "Invalid project");
    if project == "luIt8aWe" {
        ensure!(line == GameLine::Ornithe189, "Packs requires 1.8.9");
        ensure!(!crate::official_packs::BUILT_IN,"Packs is already included in the managed 1.8.9 release");
        return crate::official_packs::install(data);
    }
    let plan=prepare(line,project,false)?;
    ensure!(plan.files.len()==1,"Open Discover to review the required libraries");
    plan.apply(data)
}

pub(super) struct Plan {
    pub line: GameLine,
    pub forge: bool,
    files: Vec<(String, String, Artifact)>,
}

impl Plan {
    pub(super) fn filenames(&self) -> impl Iterator<Item=&str> {
        self.files.iter().map(|(_,_,a)|a.filename.as_str())
    }

    pub(super) fn apply(self,data:&Path)->Result<String>{
        let http=client()?;
        let folder=tempfile::tempdir()?;
        let mut paths=Vec::new();
        for (project,version,artifact) in self.files {
            let bytes=download(&http,&project,&version,artifact)?;
            let path=folder.path().join(format!("modrinth-{}.jar",paths.len()));
            std::fs::write(&path,bytes)?;
            paths.push(path);
        }
        let inputs:Vec<&Path>=paths.iter().map(|p|p.as_path()).collect();
        user_mods::import_catalog(data,&inputs,self.line,self.forge)
    }
}

fn available(project:&str)->Result<()> {
    ensure!(id(project),"Invalid project ID");
    ensure!(project!="6CCeZxnF","Hotwire is unavailable for custom clients");
    ensure!(!matches!(project,"NKspqYSQ"|"luIt8aWe"),"ForgeCompat is automatic. Use the dedicated Packs entry for Packs.");
    Ok(())
}

fn resolve(http:&Client, game:&str, loader:&str, project:Option<&str>, version:Option<&str>)->Result<Release>{
    if let Some(project)=project { available(project)?; }
    let matches = |r:&Release| id(&r.id) && id(&r.project_id)
        && project.is_none_or(|p|r.project_id==p)
        && version.is_none_or(|v|r.id==v)
        && r.version_type=="release"
        && r.game_versions.iter().any(|g|g==game)
        && r.loaders.iter().any(|l|l==loader);
    let release=if let Some(v)=version {
        ensure!(id(v),"Invalid dependency version");
        let exact: Release=query(http,&format!("version/{v}"),&[])?;
        ensure!(matches(&exact),"Required version {v} is not a stable {loader} build for {game}");
        exact
    } else {
        let p=project.context("This release requires a manually supplied file. See View for details.")?;
        let releases:Vec<Release>=query(http,&format!("project/{p}/version"),&[
            ("loaders",&format!(r#"["{loader}"]"#)),
            ("game_versions",&format!(r#"["{game}"]"#)),
        ])?;
        releases.into_iter().find(matches)
            .with_context(||format!("No stable {loader} release of {p} for Minecraft {game}"))?
    };
    available(&release.project_id)?;
    Ok(release)
}

// Resolve a bounded graph before downloading anything. The review and
// the installer share this exact set of release IDs and artifact hashes.
pub(super) fn prepare(line:GameLine, project:&str, forge:bool)->Result<Plan>{
    ensure!(!forge || line==GameLine::Ornithe189,"ForgeCompat requires 1.8.9");
    let http=client()?;
    let loader=if forge {"forge"} else {"ornithe"};
    let root=resolve(&http,line.version(),loader,Some(project),None)?;
    let mut releases=vec![root];
    let mut next=0;
    let mut edges=0;
    while next<releases.len(){
        let deps=std::mem::take(&mut releases[next].dependencies);
        next+=1;
        for dep in deps {
            if dep.dependency_type!="required" {continue}
            edges+=1;
            ensure!(edges<=48,"Too many dependency references. See View for requirements.");
            let p=dep.project_id.as_deref();
            let v=dep.version_id.as_deref();
            if let Some(found)=releases.iter().find(|r|p==Some(r.project_id.as_str()) || v==Some(r.id.as_str())){
                ensure!(p.is_none_or(|x|found.project_id==x)&&v.is_none_or(|x|found.id==x),
                    "Different releases of the same library are required. See View for details.");
                continue;
            }
            ensure!(releases.len()<12,"This install needs more than 12 files. See View for requirements.");
            let child=resolve(&http,line.version(),loader,p,v)?;
            ensure!(!releases.iter().any(|r|r.project_id==child.project_id),"Conflicting library versions");
            releases.push(child);
        }
    }
    let mut files=Vec::new();
    let mut total=0u64;
    for r in releases {
        let a=r.files.into_iter().find(|a|a.primary&&a.filename.ends_with(".jar"))
            .context("A required release has no standalone JAR")?;
        ensure!((1..=64*1024*1024).contains(&a.size),"Unsupported file size");
        total+=a.size;
        ensure!(total<=256*1024*1024,"This selection exceeds 256 MiB");
        files.push((r.project_id,r.id,a));
    }
    Ok(Plan{line,forge,files})
}

fn download(http:&Client,project:&str,version:&str,a:Artifact)->Result<Vec<u8>>{
    let prefix = format!(
        "https://cdn.modrinth.com/data/{project}/versions/{}/",
        version
    );
    let url = reqwest::Url::parse(&a.url)?;
    ensure!(
        url.as_str().starts_with(&prefix)
            && !url.as_str()[prefix.len()..].contains('/')
            && url.query().is_none()
            && url.fragment().is_none(),
        "Unsupported download location"
    );
    let response = http.get(url).send()?.error_for_status()?;
    let mut bytes = Vec::new();
    response.take(a.size + 1).read_to_end(&mut bytes)?;
    ensure!(
        bytes.len() as u64 == a.size && format!("{:x}", Sha512::digest(&bytes)) == a.hashes.sha512,
        "Download did not match publisher metadata"
    );
    Ok(bytes)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn ids() {
        assert!(id("Y6puMYGO"));
        for s in ["../", "a?b", "", "a/b"] {
            assert!(!id(s));
        }
    }
    #[test]
    #[ignore]
    fn catalog_live() {
        for line in [GameLine::Ornithe189, GameLine::Ornithe1710] {
            let hits = search(line, "", "", "downloads").unwrap();
            println!("{} projects: {}", line.version(), hits.len());
            assert!(!hits.is_empty());
        }
    }
    #[test]
    #[ignore]
    fn download_only() {
        let dir = tempfile::tempdir().unwrap();
        let id = install(dir.path(), GameLine::Ornithe189, "luIt8aWe").unwrap();
        assert_eq!(id, "packs");
        let another = tempfile::tempdir().unwrap();
        let other = install(another.path(), GameLine::Ornithe189, "7vrSE44N").unwrap();
        println!("Imported {other} into a disposable store, never launched");
    }
}
