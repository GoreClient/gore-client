struct Trust {
    url: Url,
    pin: &'static str,
    minimum: [u32; 3],
    archives: &'static str,
    profile: pilot::Root,
    fixture_ca: Option<reqwest::Certificate>,
    approved_seed: Option<pilot::SeedIdentity>,
}
fn version(text: &str) -> Result<[u32; 3]> {
    let parsed = update::numeric_version(text)?;
    ensure!(text == format!("{}.{}.{}", parsed[0], parsed[1], parsed[2]), "noncanonical version");
    Ok(parsed)
}
fn reviewed_channel() -> Result<Trust> {
    let lane = std::hint::black_box(pilot::load())?;
    let minimum = version(lane.minimum)?;
    #[cfg(feature = "gore-updater-qa")]
    let lane = match std::env::var_os("GORE_QA_CA") {
        Some(file) => pilot::Lane { fixture_ca: Some(reqwest::Certificate::from_pem(&std::fs::read(file)?)?), ..lane },
        None => lane,
    };
    ensure!(minimum > [0, 1, 0], "local QA release cannot be a friends or rehearsal payload");
    Ok(Trust { url: lane.url, pin: lane.pin, minimum, archives: lane.archives,
        profile: lane.profile, fixture_ca: lane.fixture_ca, approved_seed: lane.approved_seed })
}
struct Offer {
    raw: Vec<u8>,
    remote: Url,
    manifest: update::Manifest,
    version: [u32; 3],
}
impl Trust {
    fn accept(&self, raw: Vec<u8>) -> Result<Offer> {
        let (manifest, remote) = update::verified_manifest(&raw, &self.url, self.pin)?;
        let version = version(&manifest.version)?;
        if self.archives == "/gore/releases" { ensure!(version >= [0,1,14], "release predates the Gore feed"); }
        ensure!(version >= self.minimum, "release below approved version floor");
        ensure!(
            remote.as_str() == manifest.download
                && remote.path() == format!("{}/{}/gore-client-windows-x86_64.zip", self.archives, manifest.version)
                && remote.query().is_none() && remote.fragment().is_none(),
            "unexpected signed archive URL",
        );
        for value in [&manifest.sha256, &manifest.launcher_sha256, &manifest.client_sha256, &manifest.webview_sha256] {
            ensure!(valid_digest(value), "unexpected signed digest");
        }
        ensure!(!matches!(manifest.launcher_sha256.as_str(),
            "20d480cccee97767d4f27d10d2c4141cf0de3106a5859e6c9ba873ecd35fb01d"
                | "1052ffc46184dbc86a8d9984635666417d5b5fbc5c3edfc82a7c834b01356d49"),
            "local QA build cannot be launched from this channel");
        if version == self.minimum {
            if let Some(seed) = &self.approved_seed {
                ensure!(manifest.bytes == seed.bytes && manifest.sha256 == seed.archive
                    && manifest.launcher_sha256 == seed.launcher && manifest.client_sha256 == seed.client
                    && manifest.webview_sha256 == seed.webview,
                    "signed seed differs from the exact archive approved for this public preview");
            }
        }
        Ok(Offer { raw, remote, manifest, version })
    }
    #[allow(dead_code)] // for the open launcher; the updater asks through `newest`
    fn latest(&self, client: &Client) -> Result<Offer> {
        let response = client.get(self.url.clone()).timeout(Duration::from_secs(20)).send()?;
        ensure!(response.status() == StatusCode::OK && response.url() == &self.url, "unexpected feed response");
        let mut raw = Vec::new();
        response.take(update::MAX_MANIFEST+1).read_to_end(&mut raw)?;
        self.accept(raw)
    }
}
fn same_version(a: &Offer, b: &Offer) -> bool {
    a.version == b.version && a.manifest.platform == b.manifest.platform
        && a.remote == b.remote && a.manifest.bytes == b.manifest.bytes
        && a.manifest.sha256 == b.manifest.sha256
        && a.manifest.launcher_sha256 == b.manifest.launcher_sha256
        && a.manifest.client_sha256 == b.manifest.client_sha256
        && a.manifest.webview_sha256 == b.manifest.webview_sha256
}


#[cfg(test)]
#[test]
fn gore_feed_acceptance() -> Result<()> {
    let raw = std::fs::read(std::env::var("GORE_FEED_QA")?)?;
    let trust = reviewed_channel()?;
    let offer = trust.accept(raw.clone())?;
    ensure!(offer.manifest.version == env!("CARGO_PKG_VERSION"), "wrong signed release");
    let mut changed: serde_json::Value=serde_json::from_slice(&raw)?;
    changed["version"]=serde_json::json!("0.1.999");
    assert!(trust.accept(serde_json::to_vec(&changed)?).is_err());
    Ok(())
}
