//! The signed archive over a slow or shaky connection: a lost or stalled download goes on where it stopped.
//! Nothing here decides what is trusted. The caller checks the length and SHA-256 of the whole file.
use crate::{log, reason};
use anyhow::{Result, ensure};
use reqwest::{StatusCode, Url, blocking::{Client, Response}, header::{CONTENT_RANGE, RANGE}};
use std::{io::{self, Read}, thread, time::Duration};

/// All connections and the signed archive retry share this one budget.
pub(super) const TOTAL_LIMIT: Duration = Duration::from_secs(3600);
use std::time::Instant;
fn remaining(deadline: Instant) -> io::Result<Duration> {
    let left = deadline.saturating_duration_since(Instant::now());
    if left.is_zero() {
        return Err(io::Error::new(io::ErrorKind::TimedOut, "update download time limit reached"));
    }
    Ok(left.min(connection()))
}

#[test]
fn package_time_limit_is_shared() {
    assert_eq!(remaining(Instant::now()).unwrap_err().kind(), io::ErrorKind::TimedOut);
    assert!(remaining(Instant::now() + Duration::from_secs(5)).unwrap() <= Duration::from_secs(5));
    assert!(remaining(Instant::now() + TOTAL_LIMIT).unwrap() <= connection());
}

/// Individual connections are also bounded.
const CONNECTION: Duration = Duration::from_secs(120);
/// So many lost connections in a row without real progress mean that it will not work now.
const PATIENCE: u32 = 6;
const PROGRESS: u64 = 256 * 1024;

pub(super) struct Archive<'a> {
    deadline: Instant,
    client: &'a Client, url: Url, total: u64, got: u64, since: u64, misses: u32,
    body: Option<Response>, check: &'a dyn Fn() -> Result<()>,
}
impl<'a> Archive<'a> {
    /// The first answer is judged here, so that a refusal keeps its own reason.
    pub fn open(client: &'a Client, url: Url, total: u64, check: &'a dyn Fn() -> Result<()>, deadline: Instant) -> Result<Self> {
        let mut archive = Self { client, url, total, got: 0, since: 0, misses: 0, body: None, check, deadline };
        archive.body = Some(archive.connect()?);
        Ok(archive)
    }
    fn connect(&self) -> Result<Response> {
        let mut request = self.client.get(self.url.clone()).timeout(remaining(self.deadline)?);
        if self.got > 0 { request = request.header(RANGE, format!("bytes={}-{}", self.got, self.total - 1)); }
        let response = request.send()?;
        let wanted = if self.got > 0 { StatusCode::PARTIAL_CONTENT } else { StatusCode::OK };
        if response.status() != wanted { return Err(reason::Answer(response.status().as_u16()).into()); }
        ensure!(response.url() == &self.url, "unexpected response address");
        if self.got > 0 {
            let part = format!("bytes {}-{}/{}", self.got, self.total - 1, self.total);
            ensure!(response.headers().get(CONTENT_RANGE).is_some_and(|v| v.as_bytes() == part.as_bytes()), "server continued at the wrong place");
        }
        if response.content_length().is_some_and(|n| n != self.total - self.got) {
            return Err(anyhow::anyhow!("archive length differs from signed feed").context(crate::staging::Trouble::Download));
        }
        Ok(response)
    }
    fn lost(&mut self, why: String) -> io::Result<()> {
        self.body = None;
        if self.got - self.since >= PROGRESS { self.misses = 0; }
        self.since = self.got;
        self.misses += 1;
        log::note(&format!("download stopped at {} of {} bytes: {why}", self.got, self.total));
        if self.misses >= PATIENCE { return Err(io::Error::new(io::ErrorKind::ConnectionAborted, "the connection kept dropping")); }
        for _ in 0..self.misses * 4 {
            (self.check)().map_err(io::Error::other)?;
            thread::sleep(Duration::from_millis(250).min(remaining(self.deadline)?));
        }
        Ok(())
    }
}
impl Read for Archive<'_> {
    fn read(&mut self, buf: &mut [u8]) -> io::Result<usize> {
        if buf.is_empty() { return Ok(0); }
        while self.got < self.total {
            remaining(self.deadline)?;
            (self.check)().map_err(io::Error::other)?;
            let Some(body) = &mut self.body else {
                match self.connect() {
                    Ok(body) => self.body = Some(body),
                    Err(error) if matches!(reason::of(&error), reason::Reason::Offline) => self.lost(format!("{error:#}"))?,
                    Err(error) => return Err(io::Error::new(io::ErrorKind::ConnectionAborted, error)),
                }
                continue;
            };
            let room = buf.len().min((self.total - self.got).min(usize::MAX as u64) as usize);
            match body.read(&mut buf[..room]) {
                Ok(0) => self.lost("connection closed".into())?,
                Ok(n) => { self.got += n as u64; return Ok(n); }
                Err(error) => self.lost(error.to_string())?,
            }
        }
        Ok(0)
    }
}
#[cfg(not(feature = "gore-updater-qa"))]
fn connection() -> Duration { CONNECTION }
#[cfg(feature = "gore-updater-qa")]
fn connection() -> Duration {
    std::env::var("GORE_QA_STALL").ok().and_then(|s| s.parse().ok()).map_or(CONNECTION, Duration::from_secs)
}
