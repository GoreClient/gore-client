use anyhow::{Context, Result, bail, ensure};
use rayon::prelude::*;
use reqwest::blocking::Client;
use serde::Deserialize;
use sha1::{Digest, Sha1};
use sha2::Sha256;
use std::{
    fs::{self, File},
    io::{self, Read, Write},
    path::{Component, Path, PathBuf},
    time::Duration,
};
use tempfile::NamedTempFile;

#[derive(Clone, Deserialize)]
pub struct Artifact {
    pub url: String,
    #[serde(rename = "sha1")]
    pub sum: String,
    pub size: Option<u64>,
    pub path: Option<String>,
}

pub fn http() -> Result<Client> {
    Ok(Client::builder()
        .https_only(true)
        .user_agent(concat!("Gore/", env!("CARGO_PKG_VERSION")))
        .connect_timeout(Duration::from_secs(15))
        .timeout(Duration::from_secs(180))
        .build()?)
}

pub fn relative(value: &str) -> Result<&Path> {
    let path = Path::new(value);
    ensure!(
        !value.is_empty()
            && !value.contains(['\\', ':'])
            && path
                .components()
                .all(|part| matches!(part, Component::Normal(_))),
        "invalid relative path {value:?}"
    );
    Ok(path)
}

pub fn check_sum(value: &str, digits: usize) -> Result<()> {
    ensure!(
        value.len() == digits && value.bytes().all(|byte| byte.is_ascii_hexdigit()),
        "invalid digest in artifact metadata"
    );
    Ok(())
}

fn digest<D: Digest + Default + Write>(input: &mut impl Read) -> Result<String>
where
    sha1::digest::Output<D>: std::fmt::LowerHex,
{
    let mut hash = D::default();
    io::copy(input, &mut hash)?;
    Ok(format!("{:x}", hash.finalize()))
}

fn matches(artifact: &Artifact, file: &mut File) -> Result<bool> {
    if let Some(size) = artifact.size
        && file.metadata()?.len() != size
    {
        return Ok(false);
    }
    let actual = match artifact.sum.len() {
        40 => digest::<Sha1>(file)?,
        64 => digest::<Sha256>(file)?,
        _ => bail!("unsupported artifact digest"),
    };
    Ok(actual.eq_ignore_ascii_case(&artifact.sum))
}

pub fn fetch(client: &Client, artifact: &Artifact, path: &Path) -> Result<bool> {
    ensure!(
        matches!(artifact.sum.len(), 40 | 64),
        "unsupported artifact digest"
    );
    check_sum(&artifact.sum, artifact.sum.len())?;
    match File::open(path) {
        Ok(mut file) => {
            if matches(artifact, &mut file)? {
                return Ok(false);
            }
        }
        Err(error) if error.kind() == io::ErrorKind::NotFound => {}
        Err(error) => return Err(error).with_context(|| format!("open {}", path.display())),
    }
    let attempt = || -> Result<()> {
        let parent = path.parent().context("artifact has no parent directory")?;
        fs::create_dir_all(parent)?;
        let mut temporary = NamedTempFile::new_in(parent)?;
        let response = client.get(&artifact.url).send()?.error_for_status()?;
        if let Some(size) = artifact.size {
            io::copy(&mut response.take(size.saturating_add(1)), &mut temporary)?;
        } else {
            io::copy(&mut response.take(32 * 1024 * 1024 + 1), &mut temporary)?;
        }
        ensure!(
            matches(artifact, &mut temporary.reopen()?)?,
            "digest or size mismatch"
        );
        temporary.flush()?;
        temporary.as_file().sync_all()?;
        temporary.persist(path)?;
        Ok(())
    };
    for number in 1..=3 {
        match attempt() {
            Ok(()) => return Ok(true),
            Err(error) if number == 3 => {
                return Err(error).with_context(|| format!("download {}", path.display()));
            }
            Err(_) => std::thread::sleep(Duration::from_millis(number * 400)),
        }
    }
    unreachable!()
}

/// One bounded pool per installation. Each stage joins before its output is read.
pub(crate) struct FetchBatch<'a> {
    client: &'a Client,
    pool: rayon::ThreadPool,
}

impl<'a> FetchBatch<'a> {
    pub(crate) fn new(client: &'a Client) -> Result<Self> {
        Ok(Self {
            client,
            pool: rayon::ThreadPoolBuilder::new().num_threads(8).build()?,
        })
    }

    pub(crate) fn fetch_all(&self, files: &[(Artifact, PathBuf)]) -> Result<usize> {
        self.pool.install(|| {
            files
                .par_iter()
                .map(|(entry, path)| fetch(self.client, entry, path).map(usize::from))
                .sum()
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rejects_archive_paths_outside_the_installation() {
        for path in [
            "",
            "../outside",
            "dir/../../outside",
            "/outside",
            "C:/outside",
            "dir\\outside",
        ] {
            assert!(relative(path).is_err(), "{path:?}");
        }
        assert_eq!(relative("dir/file.jar").unwrap(), Path::new("dir/file.jar"));
    }

    #[test]
    fn rejects_same_length_corruption() -> Result<()> {
        let mut file = NamedTempFile::new()?;
        file.write_all(b"abc")?;
        let mut artifact = Artifact {
            url: String::new(),
            sum: "a9993e364706816aba3e25717850c26c9cd0d89d".into(),
            size: Some(3),
            path: None,
        };
        assert!(matches(&artifact, &mut file.reopen()?)?);
        artifact.sum.replace_range(0..1, "0");
        assert!(!matches(&artifact, &mut file.reopen()?)?);
        Ok(())
    }
}
