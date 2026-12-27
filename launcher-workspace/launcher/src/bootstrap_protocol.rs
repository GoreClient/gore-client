//! Version-bound handshake between the thin supervisor and its private launcher.
use anyhow::{Result, ensure};
use std::io::{self, BufRead, BufReader, Read, Write};

pub(crate) const GUI_ARGUMENT: &str = "--gore-bootstrap-ui";
pub(crate) const SHOW: &[u8] = b"GORE-SHOW-v1\n";
pub(crate) const MAX_MESSAGE: u64 = 128;
pub(crate) fn ready_line(version: &str) -> String { format!("GORE-READY-v1 {version}\n") }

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
