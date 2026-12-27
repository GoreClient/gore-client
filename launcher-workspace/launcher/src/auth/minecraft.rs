use super::{CachedGame, MicrosoftTokens, Provider, now, status};
use anyhow::{Context, Result, bail, ensure};
use reqwest::{StatusCode, blocking::Client};
use serde::Deserialize;
use serde_json::json;
use zeroize::Zeroize;

const MINECRAFT: &str = "https://api.minecraftservices.com";

#[derive(Deserialize)]
#[serde(rename_all = "PascalCase")]
struct XboxToken {
    token: String,
    display_claims: XboxClaims,
}

impl Drop for XboxToken {
    fn drop(&mut self) {
        self.token.zeroize();
    }
}

#[derive(Deserialize)]
struct XboxClaims {
    xui: Vec<XboxUser>,
}

#[derive(Deserialize)]
struct XboxUser {
    uhs: String,
}

#[derive(Deserialize)]
struct GameToken {
    access_token: String,
    expires_in: u64,
}

impl Drop for GameToken {
    fn drop(&mut self) {
        self.access_token.zeroize();
    }
}

#[derive(Deserialize)]
struct Profile {
    id: String,
    name: String,
    // Missing or malformed optional skin data must never fail account sign-in.
    #[serde(default)]
    skins: serde_json::Value,
}

fn skin_hash(skins: &serde_json::Value) -> Option<String> {
    let mut active = skins.as_array()?.iter().filter(|skin|
        skin.get("state").and_then(|v| v.as_str()) == Some("ACTIVE"));
    let url = active.next()?.get("url")?.as_str()?;
    if active.next().is_some() { return None; }
    // Parse metadata only. Never fetch or follow a URL supplied by a profile.
    let hash = url.strip_prefix("https://textures.minecraft.net/texture/")
        .or_else(|| url.strip_prefix("http://textures.minecraft.net/texture/"))?;
    (hash.len() == 64 && hash.bytes().all(|b| b.is_ascii_hexdigit()))
        .then(|| hash.to_ascii_lowercase())
}

#[derive(Deserialize)]
struct Entitlements {
    #[serde(default)]
    items: Vec<Entitlement>,
}

#[derive(Deserialize)]
struct Entitlement {
    name: String,
}

impl Entitlements {
    fn has_java(&self) -> bool {
        self.items
            .iter()
            .any(|entry| matches!(entry.name.as_str(), "game_minecraft" | "product_minecraft"))
    }
}

pub(super) fn exchange(
    client: &Client,
    provider: &(impl Provider + ?Sized),
    msa: &MicrosoftTokens,
) -> Result<CachedGame> {
    ensure!(
        !msa.access_token.is_empty(),
        "Microsoft returned an empty access token"
    );
    let xbox: XboxToken = status(
        client
            .post("https://user.auth.xboxlive.com/user/authenticate")
            .json(&json!({
                "Properties": {
                    "AuthMethod": "RPS",
                    "SiteName": "user.auth.xboxlive.com",
                    "RpsTicket": format!("{}{}", provider.xbox_ticket_prefix(), msa.access_token)
                },
                "RelyingParty": "http://auth.xboxlive.com",
                "TokenType": "JWT"
            }))
            .send()?,
        "Xbox sign-in",
    )?
    .json()?;
    let xsts: XboxToken = status(
        client
            .post("https://xsts.auth.xboxlive.com/xsts/authorize")
            .json(&json!({
                "Properties": {"SandboxId": "RETAIL", "UserTokens": [&xbox.token]},
                "RelyingParty": "rp://api.minecraftservices.com/",
                "TokenType": "JWT"
            }))
            .send()?,
        "Xbox authorization",
    )?
    .json()?;
    let user = xsts
        .display_claims
        .xui
        .first()
        .context("Xbox authorization omitted the user claim")?;
    let started = now()?;
    let response = client
        .post(format!("{MINECRAFT}/authentication/login_with_xbox"))
        .json(&json!({"identityToken": format!("XBL3.0 x={};{}", user.uhs, xsts.token)}))
        .send()?;
    if response.status() == StatusCode::FORBIDDEN {
        bail!(
            "Minecraft sign-in failed (403). Check Gore Client's application approval and account access"
        );
    }
    let mut game: GameToken = status(response, "Minecraft sign-in")?.json()?;
    ensure!(game.expires_in > 0, "Minecraft issued an expired token");
    verify_ownership(client, &game.access_token)?;
    let profile_response = client
        .get(format!("{MINECRAFT}/minecraft/profile"))
        .bearer_auth(&game.access_token)
        .send()?;
    if profile_response.status() == StatusCode::NOT_FOUND {
        bail!("no Minecraft Java profile was found. Create a Java profile before launching");
    }
    let profile: Profile = status(profile_response, "Minecraft Java profile lookup")?.json()?;
    let cached = CachedGame {
        skin_sha256: skin_hash(&profile.skins),
        name: profile.name,
        id: profile.id,
        access_token: std::mem::take(&mut game.access_token),
        expires_at: started
            .checked_add(game.expires_in)
            .context("invalid Minecraft token expiration")?,
    };
    cached.validate()?;
    Ok(cached)
}

fn verify_ownership(client: &Client, token: &str) -> Result<()> {
    let store: Entitlements = status(
        client
            .get(format!("{MINECRAFT}/entitlements/mcstore"))
            .bearer_auth(token)
            .send()?,
        "Minecraft store entitlement check",
    )?
    .json()?;
    if store.has_java() {
        return Ok(());
    }
    let request_id = uuid::Uuid::new_v4().to_string();
    let licenses: Entitlements = status(
        client
            .get(format!("{MINECRAFT}/entitlements/license"))
            .query(&[("requestId", request_id)])
            .bearer_auth(token)
            .send()?,
        "Minecraft license check",
    )?
    .json()?;
    ensure!(
        licenses.has_java(),
        "the account has no Minecraft Java entitlement or active license"
    );
    Ok(())
}

/// SISU launcher-login accounts use the license endpoint first, as in Modrinth.
/// The account must really own Java Edition. Any other answer counts as no.
pub(super) fn legacy_profile(client: &Client, base: &str, token: &str) -> Result<(String, String, Option<String>)> {
    let licenses: Entitlements = status(
        client
            .get(format!("{base}/entitlements/license"))
            .query(&[("requestId", uuid::Uuid::new_v4().to_string())])
            .bearer_auth(token)
            .header("Accept", "application/json")
            .send()?,
        "Minecraft Java license check",
    )?
    .json()?;
    if !licenses.has_java() {
        let store: Entitlements = status(
            client
                .get(format!("{base}/entitlements/mcstore"))
                .bearer_auth(token)
                .header("Accept", "application/json")
                .send()?,
            "Minecraft Java store entitlement check",
        )?
        .json()?;
        ensure!(
            store.has_java(),
            "the account has no verifiable Minecraft Java entitlement or active license"
        );
    }
    let response = client
        .get(format!("{base}/minecraft/profile"))
        .bearer_auth(token)
        .header("Accept", "application/json")
        .send()?;
    if response.status() == StatusCode::NOT_FOUND {
        bail!("no Minecraft Java profile was found. Create a Java profile before launching");
    }
    let profile: Profile = status(response, "Minecraft Java profile lookup")?.json()?;
    Ok((profile.id, profile.name, skin_hash(&profile.skins)))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn local_license_and_profile_checks_reject_missing_ownership_and_auth_failures() -> Result<()> {
        for case in [
            "no-java",
            "missing-profile",
            "profile-denied",
            "license-denied",
            "store-fallback",
        ] {
            let server = tiny_http::Server::http("127.0.0.1:0").unwrap();
            let base = format!("http://{}", server.server_addr());
            let worker = std::thread::spawn(move || -> Result<()> {
                let valid = serde_json::json!({"items":[{"name":"game_minecraft"}]});
                let steps = match case {
                    "no-java" => vec![
                        (
                            "/entitlements/license",
                            200,
                            serde_json::json!({"items":[]}),
                        ),
                        (
                            "/entitlements/mcstore",
                            200,
                            serde_json::json!({"items":[{"name":"game_minecraft_bedrock"}]}),
                        ),
                    ],
                    "license-denied" => vec![(
                        "/entitlements/license",
                        403,
                        serde_json::json!({"error":"fixture-secret"}),
                    )],
                    "store-fallback" => vec![
                        ("/entitlements/license", 200, serde_json::json!({})),
                        ("/entitlements/mcstore", 200, valid),
                        (
                            "/minecraft/profile",
                            200,
                            serde_json::json!({"id":"0123456789abcdef0123456789abcdef", "name":"Tester"}),
                        ),
                    ],
                    _ => vec![
                        ("/entitlements/license", 200, valid),
                        (
                            "/minecraft/profile",
                            if case == "missing-profile" { 404 } else { 401 },
                            serde_json::json!({"error":"fixture-secret"}),
                        ),
                    ],
                };
                for (path, code, body) in steps {
                    let request = server
                        .recv_timeout(std::time::Duration::from_secs(10))?
                        .context("no entitlement/profile request")?;
                    assert_eq!(request.url().split('?').next().unwrap(), path);
                    request.respond(
                        tiny_http::Response::from_string(body.to_string()).with_status_code(code),
                    )?;
                }
                Ok(())
            });
            let client = Client::builder()
                .no_proxy()
                .timeout(std::time::Duration::from_secs(10))
                .build()?;
            let result = legacy_profile(&client, &base, "fixture-game");
            if case == "store-fallback" {
                assert_eq!(result?.1, "Tester");
            } else {
                let error = result.err().context("invalid account accepted")?;
                assert!(!format!("{error:#}").contains("fixture-secret"));
            }
            worker.join().expect("fixture server panicked")?;
        }
        Ok(())
    }

    #[test]
    fn skin_face_profile_metadata_only() {
        let hash = "c".repeat(64);
        let uri = format!("https://textures.minecraft.net/texture/{hash}");
        let good = json!({"state":"ACTIVE","url":uri});
        assert_eq!(skin_hash(&json!([good])).as_deref(),Some(hash.as_str()));
        for bad in [json!(null),json!([good,good]),json!([{"state":"INACTIVE","url":uri}]),
            json!([{"state":"ACTIVE","url":format!("{uri}?extra")}]),
            json!([{"state":"ACTIVE","url":format!("https://textures.minecraft.net.invalid/texture/{hash}")}])] {
            assert!(skin_hash(&bad).is_none());
        }
    }

    #[test]
    fn accepts_java_entitlements_and_rejects_unrelated_items() -> Result<()> {
        let java: Entitlements = serde_json::from_str(r#"{"items":[{"name":"game_minecraft"}]}"#)?;
        let other: Entitlements = serde_json::from_str(
            r#"{"items":[{"name":"game_minecraft_bedrock"},{"name":"game_dungeons"}]}"#,
        )?;
        let empty: Entitlements = serde_json::from_str(r#"{"items":[]}"#)?;
        assert!(java.has_java());
        assert!(!other.has_java());
        assert!(!empty.has_java());
        Ok(())
    }
}
