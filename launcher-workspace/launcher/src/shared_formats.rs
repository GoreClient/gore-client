//! The file formats behind the shared settings: options.txt, Java Properties, waypoints and the server list.
use anyhow::{Context, Result, bail, ensure};
use std::collections::BTreeMap;

/// options.txt. Lines that are not changed stay exactly as they are, in their order.
#[derive(Default)]
pub(super) struct Options {
    raw: Vec<u8>,
}
fn line_parts(line: &[u8]) -> Option<(&[u8], &[u8])> {
    let line = line.strip_suffix(b"\n").unwrap_or(line);
    let line = line.strip_suffix(b"\r").unwrap_or(line);
    let i = line.iter().position(|b| *b == b':')?;
    Some((&line[..i], &line[i + 1..]))
}
impl Options {
    pub fn parse(raw: Vec<u8>) -> Result<Self> {
        ensure!(!raw.contains(&0), "unsupported options");
        Ok(Self { raw })
    }
    pub fn bytes(&self) -> &[u8] {
        &self.raw
    }
    fn body(&self) -> &[u8] {
        self.raw.strip_prefix(b"\xef\xbb\xbf").unwrap_or(&self.raw)
    }
    fn values<'a>(&'a self, name: &'a str) -> impl Iterator<Item = &'a [u8]> {
        self.body().split_inclusive(|c| *c == b'\n').filter_map(line_parts)
            .filter(move |(k, _)| *k == name.as_bytes()).map(|(_, v)| v)
    }
    pub fn twice(&self, name: &str) -> bool {
        self.values(name).nth(1).is_some()
    }
    /// Text that is not UTF-8 comes back damaged, which no check accepts.
    pub fn get(&self, name: &str) -> Option<String> {
        self.values(name).next().map(|v| String::from_utf8(v.to_vec()).unwrap_or("\0".into()))
    }
    pub fn set(&mut self, name: &str, value: &str) {
        let start = self.raw.len() - self.body().len();
        let mut out = self.raw[..start].to_vec();
        let mut done = false;
        for line in self.body().split_inclusive(|c| *c == b'\n') {
            match line_parts(line) {
                Some((k, old)) if k == name.as_bytes() => {
                    out.extend(&line[..k.len() + 1]);
                    out.extend(value.as_bytes());
                    out.extend(&line[k.len() + 1 + old.len()..]);
                    done = true;
                }
                _ => out.extend(line),
            }
        }
        if !done {
            let end: &[u8] = if self.body().windows(2).any(|x| x == b"\r\n") { b"\r\n" } else { b"\n" };
            if out.len() > start && !out.ends_with(b"\n") {
                out.extend(end);
            }
            out.extend(format!("{name}:{value}").as_bytes());
            out.extend(end);
        }
        self.raw = out;
    }
}

/// java.util.Properties, as `load(InputStream)` and `store(OutputStream)` treat it.
#[derive(Default)]
pub(super) struct Props(BTreeMap<String, String>);
impl Props {
    pub fn parse(raw: &[u8]) -> Result<Self> {
        ensure!(
            !raw.iter().any(|b| (*b < 32 && !matches!(b, 9 | 10 | 12 | 13)) || *b == 127),
            "not a settings file"
        );
        let mut out = BTreeMap::new();
        let mut lines = raw.split(|c| matches!(c, b'\n' | b'\r')).peekable();
        while let Some(first) = lines.next() {
            let first = trim(first);
            if first.is_empty() || matches!(first[0], b'#' | b'!') {
                continue;
            }
            let mut line = first.to_vec();
            while line.iter().rev().take_while(|b| **b == b'\\').count() % 2 == 1 {
                line.pop();
                let Some(mut next) = lines.next() else { break };
                // "\r\n" splits into an empty piece as well.
                if next.is_empty() && lines.peek().is_some() {
                    next = lines.next().unwrap_or_default();
                }
                line.extend(trim(next));
            }
            let mut i = 0;
            while i < line.len() && !matches!(line[i], b'=' | b':' | b' ' | b'\t' | b'\x0c') {
                i += if line[i] == b'\\' { 2 } else { 1 };
            }
            let i = i.min(line.len());
            let mut rest = trim(&line[i..]);
            if let Some((b'=' | b':', after)) = rest.split_first() {
                rest = trim(after);
            }
            out.insert(unescape(&line[..i])?, unescape(rest)?);
        }
        Ok(Self(out))
    }
    pub fn get(&self, key: &str) -> Option<&str> {
        self.0.get(key).map(String::as_str)
    }
    pub fn keys(&self) -> impl Iterator<Item = &str> {
        self.0.keys().map(String::as_str)
    }
    pub fn len(&self) -> usize {
        self.0.len()
    }
    pub fn set(&mut self, key: &str, value: &str) {
        self.0.insert(key.into(), value.into());
    }
    pub fn remove(&mut self, key: &str) {
        self.0.remove(key);
    }
    pub fn bytes(&self) -> Vec<u8> {
        let mut out = String::from("#Gore Client\n");
        for (k, v) in &self.0 {
            escape(&mut out, k, true);
            out.push('=');
            escape(&mut out, v, false);
            out.push('\n');
        }
        out.into_bytes()
    }
}
fn trim(mut line: &[u8]) -> &[u8] {
    while let Some((b' ' | b'\t' | b'\x0c', rest)) = line.split_first() {
        line = rest;
    }
    line
}
fn unescape(text: &[u8]) -> Result<String> {
    let mut units: Vec<u16> = Vec::with_capacity(text.len());
    let mut i = 0;
    while i < text.len() {
        if text[i] != b'\\' {
            units.push(text[i].into()); // ISO-8859-1
            i += 1;
            continue;
        }
        let Some(c) = text.get(i + 1) else { break };
        i += 2;
        units.push(match c {
            b'u' => {
                let hex = text.get(i..i + 4).filter(|h| h.iter().all(u8::is_ascii_hexdigit)).context("bad escape")?;
                i += 4;
                u16::from_str_radix(std::str::from_utf8(hex)?, 16)?
            }
            b't' => 9,
            b'n' => 10,
            b'r' => 13,
            b'f' => 12,
            other => (*other).into(),
        });
    }
    match String::from_utf16(&units) {
        Ok(text) => Ok(text),
        Err(_) => bail!("half a character"),
    }
}
fn escape(out: &mut String, text: &str, key: bool) {
    for (i, c) in text.chars().enumerate() {
        match c {
            ' ' if i == 0 || key => out.push_str("\\ "),
            '\t' => out.push_str("\\t"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\x0c' => out.push_str("\\f"),
            '\\' | '=' | ':' | '#' | '!' => {
                out.push('\\');
                out.push(c);
            }
            ' '..='~' => out.push(c),
            _ => {
                for unit in c.encode_utf16(&mut [0; 2]) {
                    out.push_str(&format!("\\u{unit:04X}"));
                }
            }
        }
    }
}

/// Rules saved before 1.8.9 knew alternatives. The bar and the backslash were ordinary letters then.
pub(super) fn current_rule(rule: &str) -> String {
    let old = !rule.starts_with("v2:") && rule.len() >= 2 && rule.is_char_boundary(2) && rule.encode_utf16().count() <= 130;
    if old { format!("v2:{}{}", &rule[..2], rule[2..].replace('\\', "\\\\").replace('|', "\\|")) } else { rule.into() }
}

pub(super) const WAYPOINTS: usize = 256;
/// None when the games would protect the file instead of using it.
pub(super) fn waypoints(raw: &[u8]) -> Option<Vec<String>> {
    let lines: Vec<String> = std::str::from_utf8(raw).ok()?.lines().filter(|l| !l.is_empty()).map(str::to_owned).collect();
    let whole = |l: &String| {
        let f: Vec<&str> = l.split('\t').collect();
        f.len() == 6 && f[2..].iter().all(|n| n.parse::<i32>().is_ok())
    };
    (lines.len() <= WAYPOINTS && lines.iter().all(whole)).then_some(lines)
}

/// Players the party module blocks, or the team tagger marks: "key name" lines. The games skip a line they do not know.
pub(super) fn players(raw: &[u8], most: usize) -> Option<Vec<String>> {
    let lines: Vec<String> = std::str::from_utf8(raw).ok()?.lines().filter(|l| !l.is_empty()).map(str::to_owned).collect();
    let whole = |l: &String| l.split_once(' ').is_some_and(|(key, name)| {
        (1..=32).contains(&key.len()) && key.bytes().all(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || c == b'_')
            && (1..=16).contains(&name.len()) && name.bytes().all(|c| c.is_ascii_alphanumeric() || c == b'_')
    });
    (lines.len() <= most && lines.iter().all(whole)).then_some(lines)
}

/// servers.dat: an uncompressed NBT compound with one list of compounds.
pub(super) struct ServerList<'a> {
    raw: &'a [u8],
    /// Where the element type, the count and the entries are.
    list: Option<(usize, usize)>,
    entries: Vec<(String, &'a [u8])>,
}
struct Nbt<'a> {
    raw: &'a [u8],
    at: usize,
}
impl<'a> Nbt<'a> {
    fn take(&mut self, n: usize) -> Option<&'a [u8]> {
        let part = self.raw.get(self.at..self.at.checked_add(n)?)?;
        self.at += n;
        Some(part)
    }
    fn byte(&mut self) -> Option<u8> {
        Some(self.take(1)?[0])
    }
    fn count(&mut self) -> Option<usize> {
        let n = i32::from_be_bytes(self.take(4)?.try_into().ok()?);
        usize::try_from(n).ok()
    }
    fn text(&mut self) -> Option<&'a [u8]> {
        let n = u16::from_be_bytes(self.take(2)?.try_into().ok()?);
        self.take(n.into())
    }
    fn skip(&mut self, tag: u8, depth: u8) -> Option<()> {
        if depth > 16 {
            return None;
        }
        match tag {
            1 => _ = self.take(1)?,
            2 => _ = self.take(2)?,
            3 | 5 => _ = self.take(4)?,
            4 | 6 => _ = self.take(8)?,
            7 => _ = { let n = self.count()?; self.take(n)? },
            8 => _ = self.text()?,
            9 => {
                let (kind, n) = (self.byte()?, self.count()?);
                if kind == 0 && n > 0 {
                    return None;
                }
                for _ in 0..n {
                    self.skip(kind, depth + 1)?;
                }
            }
            10 => loop {
                let kind = self.byte()?;
                if kind == 0 {
                    break;
                }
                self.text()?;
                self.skip(kind, depth + 1)?;
            },
            11 => _ = { let n = self.count()?; self.take(n.checked_mul(4)?)? },
            _ => return None,
        }
        Some(())
    }
}
impl<'a> ServerList<'a> {
    pub fn parse(raw: &'a [u8]) -> Option<Self> {
        let mut nbt = Nbt { raw, at: 0 };
        if nbt.byte()? != 10 {
            return None;
        }
        nbt.text()?;
        let mut out = Self { raw, list: None, entries: Vec::new() };
        loop {
            let kind = nbt.byte()?;
            if kind == 0 {
                break;
            }
            let name = nbt.text()?;
            if kind != 9 || name != b"servers" {
                nbt.skip(kind, 1)?;
                continue;
            }
            let start = nbt.at;
            let (inner, n) = (nbt.byte()?, nbt.count()?);
            if n > 0 && inner != 10 {
                return None;
            }
            for _ in 0..n {
                let from = nbt.at;
                let mut address = String::new();
                loop {
                    let kind = nbt.byte()?;
                    if kind == 0 {
                        break;
                    }
                    if nbt.text()? == b"ip" && kind == 8 {
                        address = String::from_utf8_lossy(nbt.text()?).to_ascii_lowercase();
                    } else {
                        nbt.skip(kind, 2)?;
                    }
                }
                out.entries.push((address, &raw[from..nbt.at]));
            }
            out.list = Some((start, nbt.at));
        }
        Some(out)
    }
    pub fn is_empty(&self) -> bool {
        self.entries.is_empty()
    }
    /// This list, then the servers that only the other one has.
    pub fn with(&self, other: &Self) -> Option<Vec<u8>> {
        let (start, end) = self.list?;
        let mut entries: Vec<&[u8]> = self.entries.iter().map(|(_, e)| *e).collect();
        entries.extend(other.entries.iter().filter(|(a, _)| !self.entries.iter().any(|(b, _)| a == b)).map(|(_, e)| *e));
        let mut out = self.raw[..start].to_vec();
        out.push(10);
        out.extend(i32::try_from(entries.len()).ok()?.to_be_bytes());
        out.extend(entries.concat());
        out.extend(&self.raw[end..]);
        Some(out)
    }
}
