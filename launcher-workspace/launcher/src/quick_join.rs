//! The servers on the home page. Kept in one small file beside the other launcher settings.
use anyhow::{Result, ensure};
use serde::{Deserialize, Serialize};
use std::{fs, io::Read, path::Path};

pub(crate) const MOST: usize = 9;
const FILE: &str = "quick-join.json";

#[derive(Clone, Default, PartialEq, Debug, Serialize, Deserialize)]
pub(crate) struct Server {
    pub name: String,
    pub address: String,
}

/// Host and port of a server address, or an error a player can read.
pub(crate) fn split(address: &str) -> Result<(String, u16)> {
    let address = address.trim();
    let (host, port) = match address.split_once(':') {
        Some((host, port)) => (host, port.parse().ok().filter(|p| *p != 0)),
        None => (address, Some(25565)),
    };
    ensure!(port.is_some(), "The port after : must be a number from 1 to 65535.");
    // The address becomes a game argument, so only plain host names and IPv4 pass.
    ensure!(
        !host.is_empty() && host.len() <= 253 && !host.starts_with(['-', '.']) && !host.contains("..")
            && host.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'.' || b == b'-'),
        "Enter an address like play.example.com or play.example.com:25565."
    );
    Ok((host.to_ascii_lowercase(), port.unwrap()))
}

fn defaults() -> Vec<Server> {
    [("Hypixel", "mc.hypixel.net"), ("Minemen Club", "minemen.club"), ("CavePvP", "cavepvp.com")]
        .map(|(name, address)| Server { name: name.into(), address: address.into() }).into()
}

pub(crate) fn load(data: &Path) -> Vec<Server> {
    let saved = fs::File::open(data.join(FILE)).ok()
        .and_then(|f| serde_json::from_reader::<_, Vec<Server>>(f.take(8192)).ok());
    let mut list = saved.unwrap_or_else(defaults);
    list.retain(|s| split(&s.address).is_ok());
    list.truncate(MOST);
    list
}

pub(crate) fn save(data: &Path, list: &[Server]) -> Result<()> {
    fs::create_dir_all(data)?;
    let mut file = tempfile::NamedTempFile::new_in(data)?;
    serde_json::to_writer_pretty(file.as_file_mut(), list)?;
    file.as_file().sync_all()?;
    file.persist(data.join(FILE))?;
    Ok(())
}

/// Game arguments that open this server right after the start. Makes no network call.
pub(crate) fn arguments(join: Option<&str>) -> Result<Vec<String>> {
    let Some(join) = join else { return Ok(Vec::new()) };
    let (host, port) = split(join)?;
    Ok(vec!["--server".into(), host, "--port".into(), port.to_string()])
}

/// Like `arguments`, but follows the address to the real server first. Minecraft does that for its
/// own server list and not for a server named at the start, so many addresses would never answer.
pub(crate) fn connect(join: Option<&str>) -> Result<Vec<String>> {
    match join {
        Some(join) => arguments(Some(&follow(join, lookup)?)),
        None => Ok(Vec::new()),
    }
}
/// The game's own rule: only the usual port is looked up, and without an answer the address stays.
fn follow(join: &str, find: impl FnOnce(&str) -> Option<(String, u16)>) -> Result<String> {
    let (host, port) = split(join)?;
    if port == 25565 && host.parse::<std::net::Ipv4Addr>().is_err() {
        if let Some((name, port)) = find(&host) {
            let real = format!("{}:{port}", name.trim_end_matches('.'));
            if split(&real).is_ok() {
                return Ok(real);
            }
        }
    }
    Ok(format!("{host}:{port}"))
}
#[cfg(not(windows))]
fn lookup(_: &str) -> Option<(String, u16)> { None }
#[cfg(windows)]
fn lookup(host: &str) -> Option<(String, u16)> {
    let name: Vec<u16> = format!("_minecraft._tcp.{host}").encode_utf16().chain([0]).collect();
    let (tx, rx) = std::sync::mpsc::channel();
    // Windows can take long without a network. The start does not wait for that.
    std::thread::spawn(move || { let _ = tx.send(records(&name)); });
    rx.recv_timeout(std::time::Duration::from_secs(4)).ok()?
        .into_iter().min_by_key(|r| r.0).map(|(_, host, port)| (host, port))
}
/// Priority, host and port of every service record. `name` ends with a zero.
#[cfg(windows)]
fn records(name: &[u16]) -> Vec<(u16, String, u16)> {
    use windows_sys::Win32::NetworkManagement::Dns::*;
    debug_assert_eq!(name.last(), Some(&0));
    let mut first: *mut DNS_RECORDA = std::ptr::null_mut();
    let mut found = Vec::new();
    // SAFETY: the name is zero terminated. On success Windows returns a list of wide records that
    // stays valid until DnsFree; the union is read as SRV only where the record says it is one.
    unsafe {
        if DnsQuery_W(name.as_ptr(), DNS_TYPE_SRV, DNS_QUERY_STANDARD, std::ptr::null_mut(), &mut first, std::ptr::null_mut()) != 0 {
            return found;
        }
        let mut at = first.cast::<DNS_RECORDW>();
        while !at.is_null() && found.len() < 32 {
            let r = &*at;
            if r.wType == DNS_TYPE_SRV {
                let srv = r.Data.SRV;
                if !srv.pNameTarget.is_null() {
                    let len = (0..256).take_while(|n| *srv.pNameTarget.add(*n) != 0).count();
                    let host = String::from_utf16_lossy(std::slice::from_raw_parts(srv.pNameTarget, len));
                    found.push((srv.wPriority, host, srv.wPort));
                }
            }
            at = r.pNext;
        }
        DnsFree(first.cast(), DnsFreeRecordList);
    }
    found
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn only_plain_addresses_reach_the_game() {
        assert_eq!(split(" MC.Hypixel.net ").unwrap(), ("mc.hypixel.net".into(), 25565));
        assert_eq!(split("10.0.0.2:25570").unwrap(), ("10.0.0.2".into(), 25570));
        for bad in ["", ":25565", "a b", "--demo", "host:0", "host:99999", "host:x", "a..b", "h/x", "h\"x", "h --username x"] {
            assert!(split(bad).is_err(), "{bad}");
        }
        assert_eq!(arguments(Some("play.example.com:1")).unwrap(), ["--server", "play.example.com", "--port", "1"]);
        assert!(arguments(None).unwrap().is_empty() && arguments(Some("--x")).is_err());
    }
    #[test]
    fn an_address_leads_to_its_real_server() {
        let to = |h: &str, p| { let h = h.to_owned(); move |_: &str| Some((h, p)) };
        assert_eq!(follow("CavePvP.com", |h| { assert_eq!(h, "cavepvp.com"); Some(("ddns.cavepvp.com.".into(), 25570)) }).unwrap(), "ddns.cavepvp.com:25570");
        assert_eq!(follow("a.net", |_| None).unwrap(), "a.net:25565");
        // An own port or a plain IP is taken as it is.
        assert_eq!(follow("a.net:25566", to("b.net", 1)).unwrap(), "a.net:25566");
        assert_eq!(follow("10.0.0.2", to("b.net", 1)).unwrap(), "10.0.0.2:25565");
        // A bad answer never becomes a game argument.
        for (host, port) in [("--demo", 1), ("", 1), ("b.net", 0), ("b net", 1)] {
            assert_eq!(follow("a.net", to(host, port)).unwrap(), "a.net:25565");
        }
        assert!(connect(None).unwrap().is_empty() && connect(Some("--x")).is_err());
    }
    #[test]
    fn nine_servers_fit() {
        let dir = tempfile::tempdir().unwrap();
        let many: Vec<_> = (0..12).map(|n| Server { name: n.to_string(), address: format!("s{n}.net") }).collect();
        save(dir.path(), &many).unwrap();
        assert_eq!(load(dir.path()), many[..MOST]);
    }
    #[test]
    fn servers_are_remembered_and_bad_ones_dropped() {
        let dir = tempfile::tempdir().unwrap();
        assert_eq!(load(dir.path()).len(), 3);
        let mine = vec![Server { name: "Mine".into(), address: "localhost:25566".into() }];
        save(dir.path(), &mine).unwrap();
        assert_eq!(load(dir.path()), mine);
        save(dir.path(), &[]).unwrap();
        assert!(load(dir.path()).is_empty());
        fs::write(dir.path().join(FILE), r#"[{"name":"x","address":"--evil"}]"#).unwrap();
        assert!(load(dir.path()).is_empty());
    }
}
