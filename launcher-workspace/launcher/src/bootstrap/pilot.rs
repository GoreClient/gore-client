//! The update channels. The real ones and the test one never share an address, key or data.
use anyhow::{Context, Result, ensure};
use reqwest::{Certificate, Url};
use sha2::{Digest, Sha256};
use crate::{staging::valid_digest, update};

pub(super) enum Root {
    Friends,
    Rehearsal(&'static str),
}
impl Root {
    pub fn name(&self) -> String {
        match self {
            Self::Friends => "GoreClient-Friends".to_owned(),
            Self::Rehearsal(id) => format!("GoreClient-Rehearsal-{id}"),
        }
    }
}
pub(super) struct SeedIdentity {
    pub bytes: u64,
    pub archive: &'static str,
    pub launcher: &'static str,
    pub client: &'static str,
    pub webview: &'static str,
}
pub(super) struct Lane {
    pub url: Url,
    pub pin: &'static str,
    pub minimum: &'static str,
    pub archives: &'static str,
    pub profile: Root,
    pub fixture_ca: Option<Certificate>,
    pub approved_seed: Option<SeedIdentity>,
}
#[cfg(all(feature = "gore-bootstrap-friends", feature = "gore-bootstrap-rehearsal"))]
compile_error!("choose one bootstrap lane; friends and rehearsal may not be combined");

#[cfg(all(feature = "gore-bootstrap-owner-release", any(feature = "gore-bootstrap-friends", feature = "gore-bootstrap-rehearsal")))]
compile_error!("public owner preview cannot combine with the private or loopback lane");

#[cfg(feature = "gore-bootstrap-owner-release")]
struct OwnerReleaseApproval {
    seed: &'static str,
    scope: &'static str,
    owner_scope_receipt: &'static str,
    owner_recovery_receipt: &'static str,
    stage_receipt: &'static str,
    exact_build_receipt: &'static str,
    notice_receipt: &'static str,
    evaluation_boundary: &'static str,
}
#[cfg(feature = "gore-bootstrap-owner-release")]
const OWNER_RELEASE_APPROVED: OwnerReleaseApproval = include!("../../pilot/owner-release-approved.rs");

#[cfg(feature = "gore-bootstrap-friends")]
struct FriendsApproval {
    seed: &'static str,
    scope: &'static str,
    owner_scope_receipt: &'static str,
    windows_signed_rehearsal_receipt: &'static str,
    exact_build_review_receipt: &'static str,
    minecraft_authorization_and_distribution_receipt: &'static str,
    private_access_and_windows_trust_receipt: &'static str,
    recovered_signing_identity_receipt: &'static str,
}
#[cfg(feature = "gore-bootstrap-friends")]
const APPROVED: FriendsApproval = include!("../../pilot/friends-approved.rs");

#[cfg(feature = "gore-bootstrap-rehearsal")]
struct Rehearsal {
    id: &'static str,
    seed: &'static str,
    port: u16,
    sec1: &'static str,
    sec1_sha256: &'static str,
    local_ca_pem: &'static [u8],
}
#[cfg(feature = "gore-bootstrap-rehearsal")]
const REHEARSAL: Rehearsal = include!("../../pilot/rehearsal.rs");

pub(super) fn owner_pin_digest(pin: &str) -> Result<String> {
    let key = update::owner_key(pin)?;
    let point = key.to_encoded_point(false);
    Ok(format!("{:x}", Sha256::digest(point.as_bytes())))
}

pub(super) fn load() -> Result<Lane> {
    #[cfg(feature = "gore-bootstrap-friends")]
    {
        // Public data only. There is no private key in this program.
        const OWNER_KEY: &str = "BBA6J3ZFC91HKxddPW1uWbRU1uXTSq7qs3NkfE+/1Rclrrk/wwRGy/LRGk3eljjKbrEwGyVEqx5FoHChoM0xR28=";
        const OWNER_HASH: &str = "5d358ac78e483b491eda9edd7cbb29006ffd5e2cffe935e2ddae733d804d27d3";
        const HOST: &str = "https://updates.goreclient.com";
        const PATH: &str = "/gore/windows-x86_64/latest.json";
        ensure!(APPROVED.seed == env!("CARGO_PKG_VERSION"), "candidate version differs from reviewed seed");
        ensure!(APPROVED.scope == "friends-feedback-disabled-v1", "missing friends-only pilot scope");
        let receipts = [
            APPROVED.owner_scope_receipt, APPROVED.windows_signed_rehearsal_receipt,
            APPROVED.exact_build_review_receipt, APPROVED.minecraft_authorization_and_distribution_receipt,
            APPROVED.private_access_and_windows_trust_receipt, APPROVED.recovered_signing_identity_receipt,
        ];
        let distinct: std::collections::BTreeSet<_> = receipts.iter().copied().collect();
        ensure!(distinct.len() == receipts.len() && receipts.iter().all(|p| valid_digest(p) && !p.bytes().all(|b| b == p.as_bytes()[0])),
            "missing reviewed evidence; no pilot connection allowed");
        ensure!(owner_pin_digest(OWNER_KEY)? == OWNER_HASH, "compiled owner key differs from reviewed SEC1 pin");
        let raw = format!("{HOST}{PATH}");
        let url = Url::parse(&raw)?;
        ensure!(url.scheme()=="https" && url.host_str()==Some("updates.goreclient.com") && url.port().is_none()
            && url.as_str()==raw && url.path()==PATH && url.username().is_empty(), "wrong friends update origin");
        return Ok(Lane { url, pin: OWNER_KEY, minimum: APPROVED.seed,
            archives: "/gore/releases", profile: Root::Friends, fixture_ca: None, approved_seed: None });
    }
    #[cfg(all(feature = "gore-bootstrap-rehearsal", not(feature = "gore-bootstrap-friends")))]
    {
        const OWNER_HASH: &str = "5d358ac78e483b491eda9edd7cbb29006ffd5e2cffe935e2ddae733d804d27d3";
        let r = &REHEARSAL;
        ensure!(r.seed == env!("CARGO_PKG_VERSION"), "rehearsal seed version differs");
        ensure!(r.id.len()==12 && r.id.bytes().all(|b| b.is_ascii_digit() || (b'a'..=b'f').contains(&b))
            && r.port >= 49152, "rehearsal scope or loopback port invalid");
        ensure!(owner_pin_digest(r.sec1)? == r.sec1_sha256 && r.sec1_sha256 != OWNER_HASH,
            "rehearsal requires its own disposable signing identity");
        let url = Url::parse(&format!("https://127.0.0.1:{}/rehearsal/windows-x86_64/latest.json", r.port))?;
        let ca = Certificate::from_pem(r.local_ca_pem).context("load isolated test TLS root")?;
        return Ok(Lane { url, pin: r.sec1, minimum: r.seed,
            archives: "/rehearsal/releases", profile: Root::Rehearsal(r.id), fixture_ca: Some(ca), approved_seed: None });
    }
    #[cfg(feature = "gore-bootstrap-owner-release")]
    {
        const OWNER_KEY: &str = "BBA6J3ZFC91HKxddPW1uWbRU1uXTSq7qs3NkfE+/1Rclrrk/wwRGy/LRGk3eljjKbrEwGyVEqx5FoHChoM0xR28=";
        const OWNER_HASH: &str = "5d358ac78e483b491eda9edd7cbb29006ffd5e2cffe935e2ddae733d804d27d3";
        const FEED: &str = "https://updates.goreclient.com/gore/windows-x86_64/latest.json";
        let r = std::hint::black_box(&OWNER_RELEASE_APPROVED);
        ensure!(r.seed == "0.1.3" && update::numeric_version(r.seed)? <= update::numeric_version(env!("CARGO_PKG_VERSION"))?, "wrong frozen owner release seed");
        ensure!(r.scope == "public-friends-preview-feedback-disabled-v1", "wrong owner website scope");
        ensure!(r.evaluation_boundary == "signed-stage-only:live-promotion-and-sign-in-not-exercised", "release scope overstates verification");
        ensure!(r.owner_scope_receipt == "b96a81056bb960d11730f173a97e7e51461b9549fcd8f91fb4ff032534b8ef90", "owner publication instruction not bound");
        ensure!(r.stage_receipt == "e685190e9923b8afbb2171ecd9a411540fd86766a905b4d3d00657053122f1d2"
            && r.exact_build_receipt == "31d39761335b2f614c068c55e3c8b0e92708acbda8cc42d667ba760372ca525d"
            && r.notice_receipt == "efdba6db46a7af8143ac73748ed849f51c6551c44fecc85d76f1698897e3651e", "exact reviewed archive/stage/notice proof differs");
        ensure!(r.owner_recovery_receipt == "1db461669403b9a0729814f88679debfebc72ca8441aca6701b5e7d96667c4a5", "independently verified owner recovery proof required");
        ensure!(owner_pin_digest(OWNER_KEY)? == OWNER_HASH, "compiled owner key differs from reviewed SEC1 pin");
        let url = Url::parse(FEED)?;
        ensure!(url.scheme()=="https" && url.host_str()==Some("updates.goreclient.com") && url.port().is_none()
            && url.as_str()==FEED && url.path()=="/gore/windows-x86_64/latest.json"
            && url.username().is_empty() && url.password().is_none() && url.query().is_none() && url.fragment().is_none(),
            "wrong owner preview origin");
        return Ok(Lane { url, pin: OWNER_KEY, minimum: r.seed, archives: "/gore/releases",
            profile: Root::Friends, fixture_ca: None, approved_seed: Some(SeedIdentity {
                bytes: 40248708, archive: "ac0e3edae23df7fa557d9945afef56b74674d0e39070cf75c0f7cb881051ac93",
                launcher: "e1558376a356d37996d40f845fd6585c4da5be4a8b591a8b20ee3ed2374386d9",
                client: "f63b476371b129be22875c856d435b7953118945a29159b023b1541fc2ce0896",
                webview: "86545b66cdb0603bc26b626fb9ad610cb6e71f28d468f5ea66df23b03dda96d5",
            }) });
    }
    #[cfg(not(any(feature = "gore-bootstrap-friends", feature = "gore-bootstrap-rehearsal", feature = "gore-bootstrap-owner-release")))]
    anyhow::bail!("this development build has no approved updater lane")
}
