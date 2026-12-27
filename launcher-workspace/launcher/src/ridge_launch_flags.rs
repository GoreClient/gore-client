//! Java arguments that the 1.8.9 renderer needs before the game starts.
use crate::Optimization;
use std::{io::Read, path::Path, process::Command};

#[allow(dead_code)]
mod custody { include!("vendor_jbr_windows.inc.rs"); }
const LIMIT: u64 = 1024 * 1024;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(super) struct Seed { gl_state: bool, model_scratch: bool, blocked: bool }

impl Default for Seed {
    fn default() -> Self { Self { gl_state: true, model_scratch: true, blocked: false } }
}

impl Seed {
    pub(super) fn append(self, command: &mut Command, optimization: &Optimization, cli_off: bool) -> bool {
        let (key, selected) = match optimization {
            Optimization::GlState => ("glState", self.gl_state),
            Optimization::ModelScratch => ("modelScratch", self.model_scratch),
            _ => return false,
        };
        let off = cli_off || self.blocked;
        for namespace in ["gore", "wiped"] {
            if off { command.arg(format!("-D{namespace}.performance.{key}.forceOff=true")); }
            command.arg(format!("-D{namespace}.performance.{key}={}", selected && !off));
        }
        true
    }
}

pub(super) fn load(instance: &Path) -> Seed {
    let read = || -> anyhow::Result<Seed> {
        let _parents = custody::hold_chain(instance)?;
        let path = instance.join("gore-performance.properties");
        if !custody::present(&path)? { return Ok(Seed::default()); }
        let file = custody::held_file(&path)?;
        let size = file.metadata()?.len();
        anyhow::ensure!(size <= LIMIT, "performance preference file too large");
        let mut bytes = Vec::new();
        file.take(LIMIT + 1).read_to_end(&mut bytes)?;
        anyhow::ensure!(bytes.len() as u64 == size, "performance preference file changed while held");
        // Java clears Properties on invalid escapes. A present but untrusted path is
        // different: refuse it before reading and explicitly disable these two switches.
        Ok(parse(&bytes).unwrap_or_default())
    };
    read().unwrap_or_else(|_| {
        eprintln!("event=gore_ridge_preseed_skipped reason=unverified_preferences");
        Seed { gl_state: false, model_scratch: false, blocked: true }
    })
}

fn white(b: u8) -> bool { matches!(b, b' ' | b'\t' | 12) }

fn escaped(s: &[u8]) -> Result<Vec<u16>, ()> {
    let mut out = Vec::with_capacity(s.len());
    let mut i = 0;
    while i < s.len() {
        let b = s[i];
        i += 1;
        if b != b'\\' { out.push(b.into()); continue; }
        let next = *s.get(i).ok_or(())?;
        i += 1;
        out.push(match next {
            b't' => 9, b'n' => 10, b'r' => 13, b'f' => 12,
            b'u' => {
                let mut v = 0u16;
                for _ in 0..4 {
                    let byte = *s.get(i).ok_or(())?;
                    i += 1;
                    v = (v << 4) | match byte {
                        b'0'..=b'9' => u16::from(byte - b'0'),
                        b'a'..=b'f' => u16::from(byte - b'a' + 10),
                        b'A'..=b'F' => u16::from(byte - b'A' + 10),
                        _ => return Err(()),
                    };
                }
                v
            },
            other => u16::from(other),
        });
    }
    Ok(out)
}

fn eq_ascii(decoded: &[u16], ascii: &[u8]) -> bool {
    decoded.len() == ascii.len() && decoded.iter().zip(ascii).all(|(&a, &b)| a == u16::from(b))
}
fn parse_line(line: &[u8], seed: &mut Seed) -> Result<(), ()> {
    let mut end = 0;
    let mut preceding_slash = false;
    let mut separator = false;
    while end < line.len() {
        let c = line[end];
        if !preceding_slash && (matches!(c, b'=' | b':') || white(c)) {
            separator = !white(c);
            break;
        }
        preceding_slash = c == b'\\' && !preceding_slash;
        end += 1;
    }
    let mut value_at = end;
    if separator { value_at += 1; }
    while let Some(&c) = line.get(value_at) {
        if white(c) { value_at += 1; continue; }
        if !separator && matches!(c, b':' | b'=') {
            separator = true;
            value_at += 1;
            continue;
        }
        break;
    }
    let key = escaped(&line[..end])?;
    let value = escaped(&line[value_at..])?;
    let value = value.len() == 4
        && value.iter().zip(b"true").all(|(&a, b)| a <= 127 && (a as u8).eq_ignore_ascii_case(b));
    if eq_ascii(&key, b"glState") { seed.gl_state = value; }
    if eq_ascii(&key, b"modelScratch") { seed.model_scratch = value; }
    Ok(())
}

fn parse(raw: &[u8]) -> Result<Seed, ()> {
    // Properties.load(InputStream): byte/ISO-8859-1 input and escaped UTF-16.
    // No user string reaches Command; only the two bounded booleans above.
    let mut seed = Seed::default();
    let mut logical = Vec::new();
    let mut at = 0;
    let mut continued = false;
    while at < raw.len() {
        let begin = at;
        while at < raw.len() && !matches!(raw[at], b'\r' | b'\n') { at += 1; }
        let mut line = &raw[begin..at];
        if raw.get(at) == Some(&b'\r') { at += 1; }
        if raw.get(at) == Some(&b'\n') { at += 1; }
        while line.first().is_some_and(|&b| white(b)) { line = &line[1..]; }
        if !continued && (line.is_empty() || line.first().is_some_and(|&b| matches!(b, b'#' | b'!'))) { continue; }
        continued = line.iter().rev().take_while(|&&c| c == b'\\').count() % 2 != 0;
        logical.extend_from_slice(if continued { &line[..line.len() - 1] } else { line });
        if !continued {
            parse_line(&logical, &mut seed)?;
            logical.clear();
        }
    }
    if !logical.is_empty() { parse_line(&logical, &mut seed)?; }
    Ok(seed)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn ridge_seed_preserves_saved_properties_and_vetoes() {
        let parsed = parse(b"# header\r\nglState : FaLsE\r\nmodelScratch = t\\\r\n  rUe\r\n").unwrap();
        assert!(!parsed.gl_state && parsed.model_scratch);
        assert_eq!(parse(b"glState=false\ngl\\u0053tate=TrUE\n"), Ok(Seed::default()));
        assert!(!parse(b"glState=true \n").unwrap().gl_state);
        assert_eq!(parse(b"glState=false\nunknown=\\u000z\n"), Err(()));
        let mut args = Command::new("not-an-executable-fixture");
        assert!(parsed.append(&mut args, &Optimization::GlState, false));
        assert!(parsed.append(&mut args, &Optimization::ModelScratch, true));
        assert!(!parsed.append(&mut args, &Optimization::HudBatching, false));
        assert_eq!(args.get_args().collect::<Vec<_>>(), [
            "-Dgore.performance.glState=false", "-Dwiped.performance.glState=false",
            "-Dgore.performance.modelScratch.forceOff=true", "-Dgore.performance.modelScratch=false",
            "-Dwiped.performance.modelScratch.forceOff=true", "-Dwiped.performance.modelScratch=false",
        ]);
    }
}
