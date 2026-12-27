//! Supervised builds: an explicit read-only comparison against the same
//! signed channel. It never installs: for that the launcher closes and GoreClient.exe opens again (reopen.rs).
use crate::{pilot, staging::valid_digest, update};
use anyhow::{Result, ensure};
use eframe::egui::{self, Ui};
use reqwest::{StatusCode, Url, blocking::Client, redirect::Policy};
use std::{io::Read, path::Path, sync::mpsc, time::{Duration, Instant}};
use windows_sys::Win32::UI::WindowsAndMessaging::{
    SPI_GETCLIENTAREAANIMATION, SystemParametersInfoW,
};

include!("bootstrap/channel.rs");
/// How often an open launcher looks for a new release by itself.
const EVERY: Duration = Duration::from_secs(20 * 60);
const CHECK_PROGRESS: &str = "Checking the signed release…";

fn compare(previous: &Offer, next: &Offer, running_version: &str) -> Result<Option<String>> {
    ensure!(
        previous.manifest.version == running_version,
        "running version differs"
    );
    ensure!(next.version >= previous.version, "older update refused");
    if next.version == previous.version {
        ensure!(
            same_version(previous, next),
            "conflicting same-version update"
        );
        Ok(None)
    } else {
        Ok(Some(next.manifest.version.clone()))
    }
}
/// The newer version, if there is one.
fn check(data: &Path) -> Result<Option<String>> {
    let trust = reviewed_channel()?;
    ensure!(
        matches!(trust.profile, pilot::Root::Friends),
        "unexpected release lane"
    );
    let previous = trust.accept(crate::staging::read_for_recheck(data, &trust.profile)?)?;
    let http = Client::builder()
        .https_only(true)
        .redirect(Policy::none())
        .connect_timeout(Duration::from_secs(10))
        .build()?;
    compare(&previous, &trust.latest(&http)?, env!("CARGO_PKG_VERSION"))
}

pub(super) struct Card {
    pending: Option<mpsc::Receiver<Result<Option<String>>>>,
    /// Asked by the launcher itself: a failure is not worth a message.
    quiet: bool,
    due: Instant,
    pub(super) newer: Option<String>,
    leaving: Option<mpsc::Receiver<Result<()>>>,
    left: bool,
    answer: Option<String>,
    animate: bool,
    failed: bool,
}
impl Default for Card {
    fn default() -> Self {
        // GoreClient.exe has just checked.
        Self { pending: None, quiet: false, due: Instant::now() + EVERY, newer: None, leaving: None, left: false, answer: None, animate: false, failed: false }
    }
}

impl Card {
    fn fail(&mut self) {
        self.failed = true;
        self.answer = Some("Couldn't verify updates. Check your connection and retry.".into());
    }
    fn poll(&mut self) {
        let Some(rx) = self.pending.as_ref() else { return };
        match rx.try_recv() {
            Ok(Ok(newer)) => {
                self.answer = newer.is_none().then(|| "You're up to date.".to_owned());
                self.newer = newer;
                self.failed = false;
            }
            Ok(Err(_)) | Err(mpsc::TryRecvError::Disconnected) => {
                if !self.quiet {
                    self.fail();
                }
            }
            Err(mpsc::TryRecvError::Empty) => return,
        }
        self.pending = None;
        self.due = Instant::now() + EVERY;
    }
    fn begin(&mut self, ctx: &egui::Context, data: &Path, quiet: bool) {
        let (ctx, root) = (ctx.clone(), data.to_owned());
        let (tx, rx) = mpsc::channel();
        self.pending = Some(rx);
        self.quiet = quiet;
        if !quiet {
            self.answer = None;
            self.failed = false;
        }
        if std::thread::Builder::new()
            .name("gore-check-channel".into())
            .spawn(move || {
                let _ = tx.send(check(&root));
                ctx.request_repaint();
            })
            .is_err()
        {
            self.pending = None;
            self.due = Instant::now() + EVERY;
            if !quiet {
                self.fail();
            }
        }
    }
    pub(super) fn restarting(&self) -> bool {
        self.leaving.is_some() || self.left
    }
    /// Only after the helper has answered does the window close, so a failure leaves the launcher open.
    pub(super) fn restart(&mut self, ctx: &egui::Context) {
        if self.restarting() {
            return;
        }
        let ctx = ctx.clone();
        let (tx, rx) = mpsc::channel();
        self.leaving = Some(rx);
        // If no thread starts, the sender is gone and the next tick says so.
        let _ = std::thread::Builder::new().name("gore-reopen".into()).spawn(move || {
            let _ = tx.send(crate::reopen::after_this_closes());
            ctx.request_repaint();
        });
    }
    /// Every frame. Returns what to tell the player.
    pub(super) fn tick(&mut self, ctx: &egui::Context, data: &Path, idle: bool) -> Option<&'static str> {
        self.poll();
        if let Some(rx) = self.leaving.as_ref() {
            match rx.try_recv() {
                Ok(Ok(())) => {
                    self.leaving = None;
                    self.left = true;
                    ctx.send_viewport_cmd(egui::ViewportCommand::Close);
                }
                Err(mpsc::TryRecvError::Empty) => return Some("Restarting to update..."),
                _ => {
                    self.leaving = None;
                    return Some("Couldn't restart. Close Gore Client and open it again to update.");
                }
            }
        }
        // Not during a game, and no more once an update has been found.
        if self.pending.is_none() && self.newer.is_none() {
            let wait = self.due.saturating_duration_since(Instant::now());
            if !wait.is_zero() {
                ctx.request_repaint_after(wait);
            } else if idle {
                self.begin(ctx, data, true);
            }
        }
        None
    }
    pub(super) fn show(&mut self, ui: &mut Ui, data: &Path, idle: bool) {
        self.poll();
        if let Some(version) = self.newer.clone() {
            ui.horizontal_wrapped(|ui| {
                let word = if self.restarting() { "Restarting…" } else { "Update now" };
                let button = egui::Button::new(word).min_size(egui::vec2(156., 34.)).fill(super::RED).stroke(egui::Stroke::NONE).corner_radius(0.);
                if ui.add_enabled(idle && !self.restarting(), button).clicked() {
                    self.restart(ui.ctx());
                }
                let text = if idle || self.restarting() {
                    format!("{version} is ready. Gore Client will restart.")
                } else {
                    format!("{version} is ready. Close the game to update.")
                };
                ui.add(egui::Label::new(egui::RichText::new(text).size(14.).color(super::SOFT)).wrap());
            });
            return;
        }
        ui.horizontal_wrapped(|ui| {
            let busy = self.pending.is_some() && !self.quiet;
            let response = ui.add_enabled(
                !busy,
                egui::Button::new(if busy {
                    "Checking…"
                } else if self.failed {
                    "Retry check"
                } else {
                    "Check for updates"
                })
                .min_size(egui::vec2(156., 34.))
                .fill(super::PANEL)
                .stroke(egui::Stroke::NONE)
                .corner_radius(0.),
            );
            if response.clicked() && !busy {
                let mut enabled = 0i32;
                unsafe {
                    SystemParametersInfoW(
                        SPI_GETCLIENTAREAANIMATION,
                        0,
                        (&raw mut enabled).cast(),
                        0,
                    );
                }
                self.animate = enabled != 0;
                self.begin(&ui.ctx().clone(), data, false);
            }
            let message = if self.pending.is_some() && !self.quiet {
                if self.animate {
                    let t = ui.input(|i| i.time);
                    let f = 0.5 - 0.5 * (t as f32 * 4.).cos();
                    let r = response.rect.shrink2(egui::vec2(5., 1.));
                    let x = r.left() + f * (r.width() - 30.);
                    ui.painter().line_segment(
                        [egui::pos2(x, r.bottom()), egui::pos2(x + 30., r.bottom())],
                        egui::Stroke::new(2., super::RED),
                    );
                    ui.ctx().request_repaint_after(Duration::from_millis(24));
                }
                CHECK_PROGRESS
            } else {
                self.answer
                    .as_deref()
                    .unwrap_or("Gore checks automatically at startup.")
            };
            ui.add(egui::Label::new(
                egui::RichText::new(message)
                    .size(14.)
                    .color(if self.failed {
                        egui::Color32::from_rgb(248, 157, 157)
                    } else {
                        super::SOFT
                    }),
            ).wrap());
        });
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    #[ignore = "requires official signed fixtures"]
    fn recheck_real_receipts() -> Result<()> {
        let trust = reviewed_channel()?;
        let current = std::fs::read(std::env::var("GORE_FEED_QA")?)?;
        let installed = trust.accept(current.clone())?;
        assert_eq!(compare(&installed, &installed, "0.1.7")?, None);
        let older = trust.accept(std::fs::read(std::env::var("GORE_OLD_FEED_QA")?)?)?;
        assert!(compare(&installed, &older, "0.1.7").is_err());
        assert!(compare(&installed, &installed, "0.1.8").is_err());
        assert!(compare(&older, &installed, "0.1.6")? == Some("0.1.7".to_owned()));
        let mut corrupt = current;
        corrupt[0] ^= 1;
        assert!(trust.accept(corrupt).is_err());
        let mut conflict = trust.accept(installed.raw.clone())?;
        conflict.manifest.bytes += 1;
        assert!(compare(&installed, &conflict, "0.1.7").is_err());
        Ok(())
    }
}

#[cfg(test)]
#[test]
fn offline_egui_recheck_states() {
    // No input events: this fixture never starts the network worker.
    // Inject only its response into the real Card and inspect actual egui paint commands.
    for width in [350.0, 610.0, 904.0] {
        let ctx = egui::Context::default();
        let mut card = Card::default();
        let paint = |view: &mut Card| {
            let input = egui::RawInput {
                screen_rect: Some(egui::Rect::from_min_size(
                    egui::Pos2::ZERO,
                    egui::vec2(width, 310.),
                )),
                ..Default::default()
            };
            let out = ctx.run(input, |ctx| {
                egui::CentralPanel::default().show(ctx, |ui| {
                    view.show(ui, Path::new("unused-no-io"), true);
                });
            });
            let mut text = String::new();
            for shape in out.shapes {
                if let egui::Shape::Text(label) = shape.shape {
                    assert!(!label.galley.elided, "elided update card: {}", label.galley.text());
                    text.push_str(label.galley.text());
                    text.push('\n');
                }
            }
            text
        };
        let default = paint(&mut card);
        assert!(
            default.contains("Check for updates")
                && default.contains("Gore checks automatically at startup."),
            "{default}"
        );
        let (tx, rx) = mpsc::channel();
        card.pending = Some(rx);
        card.animate = true;
        let busy = paint(&mut card);
        assert!(busy.contains(CHECK_PROGRESS), "{busy}");
        tx.send(Ok(None)).unwrap();
        let ok = paint(&mut card);
        assert!(
            card.pending.is_none()
                && ok.contains("You're up to date.")
                && !ok.contains(CHECK_PROGRESS),
            "{ok}"
        );
        let (tx, rx) = mpsc::channel();
        card.pending = Some(rx);
        card.animate = false;
        assert!(paint(&mut card).contains(CHECK_PROGRESS));
        drop(tx);
        let retry = paint(&mut card);
        assert!(
            card.failed
                && retry.contains("Retry check")
                && retry.contains("Couldn't verify updates."),
            "{retry}"
        );
        let (tx, rx) = mpsc::channel();
        card.pending = Some(rx);
        // Asked by the launcher itself: neither the wait nor a failure shows, a new release does.
        card.quiet = true;
        card.failed = false;
        assert!(!paint(&mut card).contains(CHECK_PROGRESS));
        tx.send(Err(anyhow::anyhow!("offline"))).unwrap();
        let calm = paint(&mut card);
        assert!(!card.failed && card.pending.is_none() && calm.contains("Check for updates"), "{calm}");
        let (tx, rx) = mpsc::channel();
        card.pending = Some(rx);
        tx.send(Ok(Some("0.1.99".into()))).unwrap();
        let got = paint(&mut card);
        assert!(!card.failed && got.contains("Update now") && got.contains("0.1.99 is ready."), "{got}");
        // A helper that never answers leaves the launcher open and says so.
        let (tx, rx) = mpsc::channel::<Result<()>>();
        card.leaving = Some(rx);
        assert!(card.restarting() && paint(&mut card).contains("Restarting…"));
        drop(tx);
        let mut said = None;
        let out = ctx.run(egui::RawInput::default(), |ctx| said = card.tick(ctx, Path::new("unused-no-io"), true));
        assert!(said.is_some_and(|s| s.starts_with("Couldn't restart")) && !card.restarting());
        assert!(out.viewport_output.values().all(|v| v.commands.is_empty()));
        // One that answers closes the window, once.
        let (tx, rx) = mpsc::channel();
        card.leaving = Some(rx);
        tx.send(Ok(())).unwrap();
        for closes in [1, 0] {
            let out = ctx.run(egui::RawInput::default(), |ctx| { card.tick(ctx, Path::new("unused-no-io"), true); });
            assert_eq!(out.viewport_output.values().flat_map(|v| &v.commands).filter(|c| matches!(c, egui::ViewportCommand::Close)).count(), closes);
            assert!(card.restarting());
        }
    }
}
