#![cfg_attr(not(test), windows_subsystem = "windows")]
#[cfg(not(all(target_os = "windows", target_arch = "x86_64", target_feature = "crt-static")))]
compile_error!("GoreClient.exe requires Windows x64 with target feature +crt-static");
// Gated native Windows build. No WebView or Java is needed in this supervisor.
#[path = "../update.rs"]
mod update;
#[path = "../bootstrap_protocol.rs"]
mod protocol;
mod staging;
mod reason;
mod archive;
mod log;
mod already_open;
mod ui;
#[cfg(feature = "gore-local-preview")]
mod offline_preview;
mod pilot;
#[path = "../home.rs"]
mod home;

use anyhow::{Context, Result, bail, ensure};
use reqwest::{StatusCode, Url, blocking::Client, redirect::Policy};
use std::{
    env,
    ffi::OsStr,
    io::{BufRead, BufReader, Read, Write},
    os::windows::process::CommandExt,
    path::Path,
    process::{Child, Command, Stdio},
    sync::{Arc, atomic::{AtomicBool, Ordering}, mpsc},
    thread,
    time::{Duration, Instant},
};
use staging::{Cache, VerifiedSlot, valid_digest};
use windows_sys::Win32::System::Threading::CREATE_NO_WINDOW;

include!("channel.rs");
impl Trust {
    /// The signed feed, with one more try when the connection is lost.
    fn newest(&self, client: &Client) -> Result<Offer> {
        let url = route(&self.url)?;
        let raw = twice(|error| matches!(reason::of(error), reason::Reason::Offline | reason::Reason::Download), || {
            let response = client.get(url.clone()).timeout(Duration::from_secs(40)).send()?;
            expected(&response, &url)?;
            let mut raw = Vec::new();
            response.take(update::MAX_MANIFEST+1).read_to_end(&mut raw).context(staging::Trouble::Download)?;
            Ok(raw)
        })?;
        self.accept(raw)
    }
}
/// One lost connection is no reason to give up.
fn twice<T>(again: impl Fn(&anyhow::Error) -> bool, mut work: impl FnMut() -> Result<T>) -> Result<T> {
    match work() {
        Err(error) if again(&error) => {
            log::note(&format!("trying again after: {error:#}"));
            thread::sleep(Duration::from_secs(1));
            work()
        }
        other => other,
    }
}
fn expected(response: &reqwest::blocking::Response, url: &Url) -> Result<()> {
    if response.status() != StatusCode::OK { return Err(reason::Answer(response.status().as_u16()).into()); }
    ensure!(response.url() == url, "unexpected response address");
    Ok(())
}
#[cfg(not(feature = "gore-updater-qa"))]
fn route(url: &Url) -> Result<Url> { Ok(url.clone()) }
/// Test builds only: the same signed files from a server on this PC.
#[cfg(feature = "gore-updater-qa")]
fn route(url: &Url) -> Result<Url> {
    Ok(match env::var("GORE_QA_ORIGIN") { Ok(origin) => Url::parse(&format!("{origin}{}", url.path()))?, Err(_) => url.clone() })
}
/// Held with no window to show means the last one is still closing: give it a few more seconds.
fn open_cache(data: &Path, check: &impl Fn() -> Result<()>) -> Result<Cache> {
    let start = Instant::now();
    loop {
        check()?;
        match Cache::open(data) {
            Err(error) if reason::of(&error) == reason::Reason::AlreadyOpen
                && start.elapsed() < Duration::from_secs(6) && !already_open::on_screen() => {}
            other => return other,
        }
    }
}
// The only acquisition path: GET, explicit exact URL, no redirects, no package execution.
fn version_slot(cache: &Cache, offered: &Offer, client: Option<&Client>,
    check: &impl Fn() -> Result<()>, send: &impl Fn(ui::Status)) -> Result<VerifiedSlot>
{
    check()?;
    
    let emit = |title, detail| send(ui::Status::Step(title, detail));
    match cache.existing_slot(&offered.manifest, check) {
        Ok(Some(slot)) => {
            send(ui::Status::Step("Opening Gore Client", if client.is_none() { "Using the last verified version" } else { "Files verified" }));
            return Ok(slot);
        }
        Ok(None) => {}
        Err(error) => {
            check()?;
            // Treat a security decision as final, never as a damaged package.
            if reason::stop_install(&error) { return Err(error); }
            log::note(&format!("installed {} is damaged: {error:#}", offered.manifest.version));
            emit("Repairing Gore Client", "Replacing damaged files");
            if let Some(slot) = cache.repair(&offered.manifest, check, emit)? {
                log::note(&format!("repaired {} from its saved archive", offered.manifest.version));
                emit("Opening Gore Client", "Files repaired");
                return Ok(slot);
            }
            log::note("the saved archive is damaged too");
        }
    }
    let client = client.context(NoCopy)?;
    let url = route(&offered.remote)?;
    // Only bytes that arrived in full but are not the signed ones are worth fetching again from the start.
    let deadline = Instant::now() + archive::TOTAL_LIMIT;
    let slot = twice(|error| Instant::now() < deadline && reason::of(error) == reason::Reason::Download && !error.chain().any(|e|
        e.downcast_ref::<std::io::Error>().is_some_and(|e| e.kind() == std::io::ErrorKind::ConnectionAborted)), || {
        check()?;
        emit("Downloading update", "Connecting to the download server");
        let archive = archive::Archive::open(client, url.clone(), offered.manifest.bytes, check, deadline)?;
        let reader = ui::Transfer::new(archive, offered.manifest.bytes, send);
        cache.stage_with_status(&offered.manifest, reader, check, emit)
    })?;
    log::note(&format!("installed {}", offered.manifest.version));
    send(ui::Status::Step("Opening Gore Client", "Update verified"));
    Ok(slot)
}
/// There is nothing on this PC to fall back to, so whatever went wrong before this is what matters.
#[derive(Debug)]
struct NoCopy;
impl std::fmt::Display for NoCopy {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result { f.write_str("no verified offline copy is present") }
}
impl std::error::Error for NoCopy {}
enum Start {
    Live(Child),
    Refused(anyhow::Error),
    MayBeLive(Child, anyhow::Error),
}
// No Play arguments. Use only the fixed file in a held and verified application tree.
fn start(cache: &Cache, signed: &Offer, slot: &VerifiedSlot, check: &impl Fn() -> Result<()>) -> Start {
    if let Err(error) = check() { return Start::Refused(error); }
    let mut child = match Command::new(slot.app.join("gore.exe"))
        .arg(protocol::GUI_ARGUMENT)
        .current_dir(&slot.app).env("GORE_DATA_DIR", &cache.data)
        .creation_flags(CREATE_NO_WINDOW)
        .stdin(Stdio::piped()).stdout(Stdio::piped()).stderr(Stdio::null()).spawn()
    {
        Ok(child) => child,
        Err(error) => return Start::Refused(error.into()),
    };
    let hidden = (|| -> Result<()> {
        let stdout = child.stdout.take().context("missing child supervision pipe")?;
        let (notify, ready) = mpsc::sync_channel(1);
        thread::spawn(move || {
            let mut line = Vec::new();
            let res = BufReader::new(stdout.take(protocol::MAX_MESSAGE)).read_until(b'\n', &mut line);
            let _ = notify.send(res.map(|_| line));
        });
        let expires = Instant::now() + Duration::from_secs(90);
        let expected = protocol::ready_line(&signed.manifest.version);
        loop {
            check()?;
            if Instant::now() >= expires { return Err(reason::Launcher::Silent.into()); }
            match ready.recv_timeout(Duration::from_millis(50)) {
                Ok(line) => {
                    let line = line?;
                    if line.as_slice() == expected.as_bytes() { break; }
                    let detail = match protocol::failure(&line) {
                        Some(detail) => detail,
                        // The pipe closes a moment before the program is gone.
                        None if line.is_empty() => {
                            for _ in 0..40 { if child.try_wait()?.is_some() { break; } thread::sleep(Duration::from_millis(50)); }
                            child.try_wait()?.and_then(|s| s.code()).map_or("no exit code".to_owned(), |c| format!("exit code {c:#x}"))
                        }
                        None => "unexpected readiness or version".to_owned(),
                    };
                    return Err(reason::Launcher::Quit(detail).into());
                }
                Err(mpsc::RecvTimeoutError::Timeout) => {}
                Err(_) => bail!("private launcher readiness pipe closed"),
            }
        }
        check()?;
        let mut stdin = child.stdin.take().context("missing child acknowledgement pipe")?;
        #[cfg(feature = "gore-updater-qa")]
        if env::var_os("GORE_QA_NO_WINDOW").is_some() { return Ok(()); }
        // Only now can the new window appear and allow Play, after the signed check.
        stdin.write_all(protocol::SHOW)?;
        Ok(())
    })();
    if let Err(error) = hidden {
        drop(child.stdin.take());
        let stopped = child.try_wait().ok().flatten().is_some()
            || child.kill().is_ok() && child.wait().is_ok();
        return if stopped { Start::Refused(error) }
            else { Start::MayBeLive(child, error.context("could not confirm private launcher stopped")) };
    }
    Start::Live(child)
}

fn supervise(trust: Trust, cancelled: Arc<AtomicBool>, send: impl Fn(ui::Status)) -> Result<()> {
    let check = || {
        ensure!(!cancelled.load(Ordering::Acquire), "setup cancelled");
        Ok(())
    };
    check()?;
    let (data, moved) = staging::data_folder(&trust.profile).context(staging::Trouble::Folder)?;
    log::begin(&data);
    log::note(concat!("GoreClient ", env!("CARGO_PKG_VERSION"), " started"));
    if let Some(moved) = moved { log::note(&moved); }
    let cache = open_cache(&data, &check)?;
    // Losing this small file must not lock the player out: without it this is simply a first start.
    let previous = cache.last_active().and_then(|raw| raw.map(|raw| trust.accept(raw)).transpose()).unwrap_or_else(|error| {
        log::note(&format!("the record of the last version is unusable: {error:#}"));
        None
    });
    let mut builder = Client::builder().https_only(true).redirect(Policy::none())
        .connect_timeout(Duration::from_secs(20));
    if let Some(ca) = &trust.fixture_ca {
        // Isolated fixture trust only; no system CA changes or proxy traffic.
        builder = builder.no_proxy().tls_built_in_root_certs(false).add_root_certificate(ca.clone());
    }
    let client = builder.build()?;
    send(ui::Status::Step("Checking for updates", "Verifying the signed release from Gore Client"));
    let next = trust.newest(&client).and_then(|remote| {
        if let Some(last) = &previous {
            ensure!(remote.version >= last.version, "older feed refused");
            if remote.version == last.version {
                ensure!(same_version(last, &remote), "conflicting same-version feed refused");
                return Ok(None);
            }
        }
        Ok(Some(remote))
    });
    let mut first_error = None;
    match next {
        Ok(Some(next)) => {
            send(ui::Status::Step("Checking files", "Verifying the local installation"));
            match version_slot(&cache, &next, Some(&client), &check, &send) {
                Ok(slot) => match start(&cache, &next, &slot, &check) {
                    Start::Live(mut child) => {
                        // Only an owned version-matched ready child may become the offline slot.
                        // A pointer failure does not authorize launching a second child.
                        let saved = cache.commit_active(&next.raw);
                        log::note(&format!("opened {}", next.manifest.version));
                        send(ui::Status::Handoff);
                        let _ = child.wait()?;
                        // The launcher ran and closed normally; the next start checks this version again.
                        if let Err(error) = saved { log::note(&format!("could not remember this version: {error:#}")); }
                        return Ok(());
                    }
                    Start::Refused(error) => first_error = Some(error),
                    Start::MayBeLive(mut child, error) => {
                        let _ = child.wait();
                        return Err(error);
                    }
                }
                Err(error) => first_error = Some(error),
            }
        }
        Ok(None) => { send(ui::Status::Step("Up to date", "Checking your local files")); }
        Err(error) => first_error = Some(error),
    }
    check()?;
    let Some(last) = previous else {
        return Err(first_error.unwrap_or_else(|| NoCopy.into()));
    };
    if first_error.as_ref().is_some_and(reason::stop_install) {
        return Err(first_error.unwrap());
    }
    if let Some(error) = &first_error {
        log::note(&format!("update skipped, trying {} instead: {error:#}", last.manifest.version));
        send(ui::Status::Step("Update unavailable", "Checking your last verified copy"));
    }
    // Reverify the signed retained archive and every installed file. A damaged copy is rebuilt
    // from verified bytes only; a locally altered tree is never opened.
    let result = version_slot(&cache, &last, if first_error.is_none() { Some(&client) } else { None }, &check, &send)
        .and_then(|slot| match start(&cache, &last, &slot, &check) {
            Start::Live(mut child) => {
                log::note(&format!("opened {}", last.manifest.version));
                send(ui::Status::Handoff);
                let _ = child.wait()?;
                Ok(())
            }
            Start::Refused(error) => Err(error),
            Start::MayBeLive(mut child, error) => {
                let _ = child.wait();
                Err(error)
            }
        });
    match (result, first_error) {
        (Err(error), Some(first)) => {
            log::note(&format!("the last version did not open either: {error:#}"));
            // Without internet an installed copy still opens. If it does not, that is what the player has to fix.
            let network = reason::of(&first).network();
            Err(if network && error.downcast_ref::<NoCopy>().is_none() { error } else { first })
        }
        (result, _) => result,
    }
}

fn main() {
    let args: Vec<_> = env::args_os().skip(1).collect();
    match args.as_slice() {
        [] => match reviewed_channel() {
            #[cfg(feature = "gore-local-preview")]
            Ok(trust) => ui::open(move |cancel, proxy| offline_preview::run(trust, cancel, proxy)),
            #[cfg(not(feature = "gore-local-preview"))]
            Ok(trust) => ui::open(move |cancel, proxy| supervise(trust, cancel, proxy)),
            Err(_) => ui::dialog("This Gore Client build has no approved release channel. It will not connect, install files or open Minecraft.", true),
        },
        [flag, root] if flag == OsStr::new("--preview-old-gore-data") || flag == OsStr::new("--preview-old-wiped-data") => {
            match staging::preview_legacy(Path::new(root)) {
                Ok(summary) => ui::dialog(&summary, false),
                Err(_) => ui::dialog("Could not safely read this old profile. No files were copied.", true),
            }
        }
        [flag] if flag == OsStr::new("--version") => {
            ui::dialog(concat!("Gore Client ", env!("CARGO_PKG_VERSION")), false);
        }
        _ => ui::dialog(
            "Open GoreClient.exe to check for updates and launch.\n\nOptional: --preview-old-gore-data <absolute folder> checks eligible old saves and settings without copying files.",
            false,
        ),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[cfg(not(any(feature = "gore-bootstrap-friends", feature = "gore-bootstrap-rehearsal", feature = "gore-bootstrap-owner-release")))]
    #[test]
    fn development_build_is_disabled() {
        assert!(reviewed_channel().is_err());
    }
    #[test]
    fn strict_versions() {
        for name in ["../0.1.2", "0.1.01", "0.1", "", "0.1.4294967296", "0.1.0.2"] {
            assert!(version(name).is_err(), "{name}");
        }
        assert_eq!(version("0.10.0").unwrap(), [0, 10, 0]);
    }
}
