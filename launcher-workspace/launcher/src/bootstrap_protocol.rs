//! Version-bound handshake between the thin supervisor and its private launcher.
use anyhow::{Result, ensure};
use std::io::{self, BufRead, BufReader, Read, Write};

pub(crate) const GUI_ARGUMENT: &str = "--gore-bootstrap-ui";
pub(crate) const SHOW: &[u8] = b"GORE-SHOW-v1\n";
pub(crate) const MAX_MESSAGE: u64 = 512;
pub(crate) fn ready_line(version: &str) -> String { format!("GORE-READY-v1 {version}\n") }

const FAILED: &str = "GORE-FAILED-v1 ";
/// Tell the updater why no window will open. Older updaters read this as any other wrong answer.
#[allow(dead_code)]
pub(crate) fn child_failed(error: &anyhow::Error) {
    let text: String = format!("{error:#}").chars().map(|c| if c.is_control() { ' ' } else { c }).take(300).collect();
    // After a normal start nobody listens any more, so this must not panic.
    let _ = io::stdout().lock().write_all(format!("{FAILED}{text}\n").as_bytes());
}
#[allow(dead_code)]
pub(crate) fn failure(line: &[u8]) -> Option<String> {
    String::from_utf8_lossy(line).strip_prefix(FAILED).map(|t| t.trim().to_owned())
}

pub(crate) fn child_ready(version: &str) -> Result<()> {
    // Called after the native UI is initialized and before its window is shown.
    {
        let mut stdout = io::stdout().lock();
        stdout.write_all(ready_line(version).as_bytes())?;
        stdout.flush()?;
    }
    let mut allowed = Vec::new();
    BufReader::new(io::stdin().lock().take(MAX_MESSAGE)).read_until(b'\n', &mut allowed)?;
    ensure!(allowed == SHOW, "Gore Client startup was not acknowledged");
    Ok(())
}
