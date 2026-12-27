#![cfg_attr(not(test), windows_subsystem = "windows")]
#[cfg(not(all(target_os = "windows", target_arch = "x86_64", target_feature = "crt-static")))]
compile_error!("GoreClient.exe requires Windows x64 with target feature +crt-static");
// Gated native Windows build. No WebView or Java is needed in this supervisor.
#[path = "../update.rs"]
mod update;
#[path = "../bootstrap_protocol.rs"]
mod protocol;
mod staging;
mod ui;
#[cfg(feature = "gore-local-preview")]
mod offline_preview;
mod pilot;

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
// The only acquisition path: GET, explicit exact URL, no redirects, no package execution.
fn version_slot(cache: &Cache, offered: &Offer, client: Option<&Client>,
    check: &impl Fn() -> Result<()>, send: &impl Fn(ui::Status)) -> Result<VerifiedSlot>
{
    check()?;
    
    if let Some(slot) = cache.existing_slot(&offered.manifest, check)? {
        send(ui::Status::Step("Opening Gore Client", if client.is_none() { "Using the last verified version" } else { "Files verified" }));
        return Ok(slot);
    }
    let client = client.context("no verified offline copy is present")?;
    send(ui::Status::Step("Downloading update", "Connecting to the download server"));
    let response = client.get(offered.remote.clone()).timeout(Duration::from_secs(480)).send()?;
    ensure!(response.status() == StatusCode::OK && response.url() == &offered.remote,
        "unexpected archive response");
    if let Some(length) = response.content_length() {
        ensure!(length == offered.manifest.bytes, "archive length differs from signed feed");
    }
    let reader = ui::Transfer::new(response, offered.manifest.bytes, send);
    let slot = cache.stage_with_status(&offered.manifest, reader, check, |title,detail| send(ui::Status::Step(title,detail)))?;
    send(ui::Status::Step("Opening Gore Client", "Update verified"));
    Ok(slot)
}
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
        let expires = Instant::now() + Duration::from_secs(40);
        let expected = protocol::ready_line(&signed.manifest.version);
        loop {
            check()?;
            ensure!(child.try_wait()?.is_none(), "private launcher exited before showing a verified window");
            ensure!(Instant::now() < expires, "launcher readiness timed out");
            match ready.recv_timeout(Duration::from_millis(50)) {
                Ok(line) => {
                    ensure!(line?.as_slice() == expected.as_bytes(), "unexpected launcher readiness or version");
                    break;
                }
                Err(mpsc::RecvTimeoutError::Timeout) => {}
                Err(_) => bail!("private launcher readiness pipe closed"),
            }
        }
        check()?;
        let mut stdin = child.stdin.take().context("missing child acknowledgement pipe")?;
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
    let cache = Cache::open(&trust.profile)?;
    let previous = cache.last_active()?.map(|raw| trust.accept(raw)).transpose()?;
    let mut builder = Client::builder().https_only(true).redirect(Policy::none())
        .connect_timeout(Duration::from_secs(10));
    if let Some(ca) = &trust.fixture_ca {
        // Isolated fixture trust only; no system CA changes or proxy traffic.
        builder = builder.no_proxy().tls_built_in_root_certs(false).add_root_certificate(ca.clone());
    }
    let client = builder.build()?;
    send(ui::Status::Step("Checking for updates", "Verifying the signed release from Gore Client"));
    let next = trust.latest(&client).and_then(|remote| {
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
                        send(ui::Status::Handoff);
                        let _ = child.wait()?;
                        saved?;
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
        return Err(first_error.unwrap_or_else(|| anyhow::anyhow!("no verified offline release is available")));
    };
    if first_error.is_some() {
        send(ui::Status::Step("Update unavailable", "Checking your last verified copy"));
    }
    // Reverify the signed retained archive and every installed file. Do not redownload or
    // trust a locally altered tree when a signed newer offer could not be activated.
    let slot = version_slot(&cache, &last, if first_error.is_none() { Some(&client) } else { None }, &check, &send)?;
    match start(&cache, &last, &slot, &check) {
        Start::Live(mut child) => {
            send(ui::Status::Handoff);
            let _ = child.wait()?;
            Ok(())
        }
        Start::Refused(error) => Err(error),
        Start::MayBeLive(mut child, error) => {
            let _ = child.wait();
            Err(error)
        }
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
