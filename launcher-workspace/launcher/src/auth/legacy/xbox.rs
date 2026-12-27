use super::{Endpoints, Registration, SCOPE};
use crate::auth::{
    CachedGame, MicrosoftTokens, OAuthError, REFRESH_MARGIN, now, status, store::PlatformStore,
};
use anyhow::{Context, Result, bail, ensure};
use base64::{
    Engine,
    engine::general_purpose::{STANDARD, URL_SAFE_NO_PAD},
};
use p256::ecdsa::{Signature, SigningKey, signature::Signer};
use reqwest::{
    StatusCode, Url,
    blocking::{Client, Response},
};
use serde::{Deserialize, Serialize, de::DeserializeOwned};
use serde_json::{Value, json};
use std::{path::Path, time::Instant};
use uuid::Uuid;
use zeroize::{Zeroize, Zeroizing};

#[derive(Deserialize, Serialize)]
struct DeviceRecord {
    issuer: crate::auth::Identity,
    binding: String,
    id: Uuid,
    secret: Vec<u8>,
    token: Option<XboxToken>,
}

impl Drop for DeviceRecord {
    fn drop(&mut self) {
        self.secret.zeroize();
    }
}

#[derive(Deserialize, Serialize)]
#[serde(rename_all = "PascalCase")]
struct XboxToken {
    token: String,
    not_after: String,
    #[serde(default)]
    display_claims: Value,
}

impl XboxToken {
    fn expires_at(&self) -> Result<u64> {
        ensure!(!self.token.is_empty(), "Xbox returned an empty token");
        let time = chrono::DateTime::parse_from_rfc3339(&self.not_after)
            .context("invalid Xbox token expiration")?
            .timestamp();
        time.try_into().context("invalid Xbox token expiration")
    }
    fn validate(&self, clock: &Clock) -> Result<()> {
        ensure!(
            self.expires_at()? > clock.now().saturating_add(REFRESH_MARGIN),
            "Xbox issued a token that is expired or too close to expiry"
        );
        Ok(())
    }
}

impl Drop for XboxToken {
    fn drop(&mut self) {
        self.token.zeroize();
    }
}

struct Clock {
    unix: u64,
    anchor: Instant,
}
impl Clock {
    fn new() -> Result<Self> {
        Ok(Self {
            unix: now()?,
            anchor: Instant::now(),
        })
    }
    fn now(&self) -> u64 {
        self.unix.saturating_add(self.anchor.elapsed().as_secs())
    }
    fn observe(&mut self, response: &Response) {
        if let Some(time) = response
            .headers()
            .get(reqwest::header::DATE)
            .and_then(|v| v.to_str().ok())
            .and_then(|v| chrono::DateTime::parse_from_rfc2822(v).ok())
            .and_then(|v| u64::try_from(v.timestamp()).ok())
        {
            self.unix = time;
            self.anchor = Instant::now();
        }
    }
    fn local_expiry(&self, expiry: u64) -> Result<u64> {
        // Store a deadline on the local clock, retaining the server's remaining lifetime.
        now()?
            .checked_add(expiry.saturating_sub(self.now()))
            .context("invalid local token expiration")
    }
}

pub(super) struct Device {
    store: PlatformStore,
    record: DeviceRecord,
    key: SigningKey,
    clock: Clock,
    session_id: Option<Zeroizing<String>>,
    oauth_expiry: Option<u64>,
}

impl Device {
    pub(super) fn open(root: &Path, registration: &Registration) -> Result<Self> {
        let binding = registration.binding();
        let store =
            PlatformStore::new_scoped(root, &registration.identity, &format!("-device-{binding}"))?;
        let record = match store.load_record::<DeviceRecord>()? {
            Some(record) => {
                ensure!(
                    record.issuer == registration.identity && record.binding == binding,
                    "protected device belongs to another application or protocol configuration"
                );
                record
            }
            None => {
                let key = SigningKey::random(&mut p256::elliptic_curve::rand_core::OsRng);
                DeviceRecord {
                    issuer: registration.identity.clone(),
                    binding,
                    id: Uuid::new_v4(),
                    secret: key.to_bytes().to_vec(),
                    token: None,
                }
            }
        };
        let key =
            SigningKey::from_slice(&record.secret).context("read the protected Xbox device key")?;
        Ok(Self {
            store,
            record,
            key,
            clock: Clock::new()?,
            session_id: None,
            oauth_expiry: None,
        })
    }

    fn proof(&self) -> Value {
        let point = self.key.verifying_key().to_encoded_point(false);
        json!({"kty":"EC", "crv":"P-256", "alg":"ES256", "use":"sig",
            "x": URL_SAFE_NO_PAD.encode(point.x().expect("uncompressed P-256 x")),
            "y": URL_SAFE_NO_PAD.encode(point.y().expect("uncompressed P-256 y"))})
    }

    fn signed<T: DeserializeOwned>(
        &mut self,
        client: &Client,
        url: &str,
        body: Value,
        step: &str,
        contract: bool,
    ) -> Result<(T, reqwest::header::HeaderMap)> {
        let path = Url::parse(url)?.path().to_owned();
        let body = secret_json(body)?;
        let signature = signature(&self.key, self.clock.now(), &path, &body)?;
        let mut request = client
            .post(url)
            .header("Signature", signature)
            .header("Content-Type", "application/json; charset=utf-8")
            .header("Accept", "application/json");
        if contract {
            request = request.header("x-xbl-contract-version", "1");
        }
        let response = request.body(body.to_vec()).send()?;
        self.clock.observe(&response);
        let response = status(response, step)?;
        let headers = response.headers().clone();
        let value = response
            .json()
            .with_context(|| format!("read {step} response"))?;
        Ok((value, headers))
    }

    fn ensure_token(&mut self, client: &Client, endpoints: &Endpoints) -> Result<()> {
        if let Some(token) = &self.record.token
            && token.expires_at()? > self.clock.now().saturating_add(REFRESH_MARGIN)
        {
            return Ok(());
        }
        let body = json!({"Properties":{"AuthMethod":"ProofOfPossession", "Id":format!("{{{}}}", self.record.id.to_string().to_uppercase()),
            "DeviceType":"Win32", "Version":"10.16.0", "ProofKey":self.proof()},
            "RelyingParty":"http://auth.xboxlive.com", "TokenType":"JWT"});
        let (token, _) = self.signed::<XboxToken>(
            client,
            &endpoints.device,
            body,
            "Xbox device authentication",
            true,
        )?;
        token.validate(&self.clock)?;
        self.record.token = Some(token);
        self.store.save_record(&self.record)
    }

    fn token(&self) -> Result<&str> {
        Ok(&self
            .record
            .token
            .as_ref()
            .context("Xbox device has no token")?
            .token)
    }

    pub(super) fn begin(
        &mut self,
        client: &Client,
        registration: &Registration,
        endpoints: &Endpoints,
        challenge: &str,
        state: &str,
    ) -> Result<(Zeroizing<String>, Url)> {
        self.session_id = None;
        self.oauth_expiry = None;
        self.ensure_token(client, endpoints)?;
        #[derive(Deserialize)]
        #[serde(rename_all = "PascalCase")]
        struct Redirect {
            msa_oauth_redirect: String,
        }
        let body = json!({"AppId":registration.identity.application_id, "TitleId":registration.title_id,
            "DeviceToken":self.token()?, "Offers":[SCOPE], "Query":{"code_challenge":challenge,"code_challenge_method":"S256","state":state,"prompt":"select_account"},
            "RedirectUri":registration.redirect.as_str(), "Sandbox":"RETAIL", "TokenType":"code"});
        let (redirect, headers) = self.signed::<Redirect>(
            client,
            &endpoints.authenticate,
            body,
            "Xbox SISU authentication",
            true,
        )?;
        let session_id = headers
            .get("X-SessionId")
            .and_then(|v| v.to_str().ok())
            .filter(|v| !v.is_empty())
            .context("SISU omitted X-SessionId")?
            .to_owned();
        let url = microsoft_redirect(&redirect.msa_oauth_redirect)?;
        Ok((Zeroizing::new(session_id), url))
    }

    pub(super) fn code(
        &mut self,
        client: &Client,
        registration: &Registration,
        endpoints: &Endpoints,
        code: &str,
        verifier: &str,
        session_id: Zeroizing<String>,
    ) -> Result<MicrosoftTokens> {
        let response = client
            .post(&endpoints.token)
            .form(&[
                ("grant_type", "authorization_code"),
                ("client_id", registration.identity.application_id.as_str()),
                ("redirect_uri", registration.redirect.as_str()),
                ("scope", SCOPE),
                ("code", code),
                ("code_verifier", verifier),
            ])
            .send()?;
        let tokens = self.oauth(status(response, "Microsoft authorization code exchange")?)?;
        self.session_id = Some(session_id);
        Ok(tokens)
    }

    pub(super) fn refresh(
        &mut self,
        client: &Client,
        registration: &Registration,
        endpoints: &Endpoints,
        token: &str,
    ) -> Result<Option<MicrosoftTokens>> {
        self.session_id = None;
        self.oauth_expiry = None;
        let response = client
            .post(&endpoints.token)
            .form(&[
                ("grant_type", "refresh_token"),
                ("client_id", registration.identity.application_id.as_str()),
                ("redirect_uri", registration.redirect.as_str()),
                ("scope", SCOPE),
                ("refresh_token", token),
            ])
            .send()?;
        let code = response.status();
        if code.is_success() {
            return self.oauth(response).map(Some);
        }
        if code == StatusCode::BAD_REQUEST
            && response
                .json::<OAuthError>()
                .is_ok_and(|body| body.error == "invalid_grant")
        {
            return Ok(None);
        }
        bail!("Microsoft token renewal failed ({code})")
    }

    fn oauth(&mut self, response: Response) -> Result<MicrosoftTokens> {
        #[derive(Deserialize)]
        struct OAuth {
            #[serde(flatten)]
            tokens: MicrosoftTokens,
            expires_in: u64,
        }
        self.clock.observe(&response);
        let oauth: OAuth = response.json().context("read Microsoft token response")?;
        ensure!(
            !oauth.tokens.access_token.is_empty() && oauth.expires_in > REFRESH_MARGIN,
            "Microsoft issued an empty or expired access token"
        );
        self.oauth_expiry = Some(
            self.clock
                .now()
                .checked_add(oauth.expires_in)
                .context("invalid Microsoft token expiration")?,
        );
        Ok(oauth.tokens)
    }

    pub(super) fn complete(
        &mut self,
        client: &Client,
        registration: &Registration,
        endpoints: &Endpoints,
        tokens: &MicrosoftTokens,
    ) -> Result<CachedGame> {
        let oauth_expiry = self
            .oauth_expiry
            .context("Microsoft token has no legacy lifecycle context")?;
        ensure!(
            !tokens.access_token.is_empty()
                && oauth_expiry > self.clock.now().saturating_add(REFRESH_MARGIN),
            "Microsoft token expired before Xbox authorization"
        );
        self.ensure_token(client, endpoints)?;
        #[derive(Deserialize)]
        #[serde(rename_all = "PascalCase")]
        struct Authorized {
            title_token: XboxToken,
            user_token: XboxToken,
        }
        let body = json!({"AccessToken":format!("t={}", tokens.access_token), "AppId":registration.identity.application_id,
            "DeviceToken":self.token()?, "ProofKey":self.proof(), "Sandbox":"RETAIL", "SessionId":self.session_id.as_deref().map(|s| s.as_str()),
            "SiteName":"user.auth.xboxlive.com", "RelyingParty":"http://xboxlive.com", "UseModernGamertag":true});
        let (authorized, _) = self.signed::<Authorized>(
            client,
            &endpoints.authorize,
            body,
            "Xbox SISU authorization",
            false,
        )?;
        self.session_id = None;
        authorized.title_token.validate(&self.clock)?;
        authorized.user_token.validate(&self.clock)?;
        let body = json!({"RelyingParty":"rp://api.minecraftservices.com/", "TokenType":"JWT",
            "Properties":{"SandboxId":"RETAIL", "UserTokens":[authorized.user_token.token], "DeviceToken":self.token()?, "TitleToken":authorized.title_token.token}});
        let (xsts, _) = self.signed::<XboxToken>(
            client,
            &endpoints.xsts,
            body,
            "Xbox XSTS authorization",
            true,
        )?;
        xsts.validate(&self.clock)?;
        let uhs = xsts
            .display_claims
            .get("xui")
            .and_then(|v| v.get(0))
            .and_then(|v| v.get("uhs"))
            .and_then(Value::as_str)
            .filter(|v| !v.is_empty())
            .context("Xbox XSTS authorization omitted the user hash")?;
        let started = self.clock.now();
        let body = secret_json(
            json!({"platform":"PC_LAUNCHER", "xtoken":format!("XBL3.0 x={uhs};{}", xsts.token)}),
        )?;
        let response = client
            .post(format!("{}/launcher/login", endpoints.minecraft))
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .body(body.to_vec())
            .send()?;
        if response.status() == StatusCode::FORBIDDEN {
            bail!(
                "Minecraft launcher sign-in failed (403); check Gore's application/title authorization and account access"
            );
        }
        self.clock.observe(&response);
        #[derive(Deserialize)]
        struct GameToken {
            access_token: String,
            expires_in: Option<u64>,
        }
        impl Drop for GameToken {
            fn drop(&mut self) {
                self.access_token.zeroize();
            }
        }
        let mut game: GameToken = status(response, "Minecraft launcher sign-in")?.json()?;
        let expiry = game_expiry(&game.access_token, game.expires_in, started, oauth_expiry)?;
        ensure!(
            expiry > self.clock.now().saturating_add(REFRESH_MARGIN),
            "Minecraft issued a token that is expired or too close to expiry"
        );
        let result = crate::auth::minecraft::legacy_profile(
            client,
            &endpoints.minecraft,
            &game.access_token,
        )?;
        ensure!(
            expiry > self.clock.now().saturating_add(REFRESH_MARGIN),
            "Minecraft token expired during account verification; retry sign-in"
        );
        let cached = CachedGame {
            skin_sha256: result.2,
            name: result.1,
            id: result.0,
            access_token: std::mem::take(&mut game.access_token),
            expires_at: self.clock.local_expiry(expiry)?,
        };
        cached.validate()?;
        Ok(cached)
    }
}

fn microsoft_redirect(value: &str) -> Result<Url> {
    let url = Url::parse(value).context("read SISU's Microsoft browser URL")?;
    ensure!(
        url.scheme() == "https"
            && url.host_str() == Some("login.live.com")
            && url.port_or_known_default() == Some(443)
            && url.username().is_empty()
            && url.password().is_none()
            && url.fragment().is_none(),
        "SISU returned an unexpected Microsoft browser URL"
    );
    Ok(url)
}

fn game_expiry(
    token: &str,
    expires_in: Option<u64>,
    started: u64,
    oauth_expiry: u64,
) -> Result<u64> {
    ensure!(!token.is_empty(), "Minecraft returned an empty token");
    // Modrinth bounds launcher tokens by the OAuth lifetime. Honor shorter service/JWT deadlines too.
    let mut expiry = oauth_expiry;
    if let Some(seconds) = expires_in {
        expiry = expiry.min(
            started
                .checked_add(seconds)
                .context("invalid Minecraft token expiration")?,
        );
    }
    let parts: Vec<_> = token.split('.').collect();
    if parts.len() == 3 {
        let payload = Zeroizing::new(
            URL_SAFE_NO_PAD
                .decode(parts[1])
                .context("invalid Minecraft token lifetime claims")?,
        );
        #[derive(Deserialize)]
        struct Claims {
            exp: u64,
        }
        let claims: Claims =
            serde_json::from_slice(&payload).context("Minecraft token omitted expiration")?;
        // Lifetime only; entitlement/profile requests establish account access, never these unverified claims.
        expiry = expiry.min(claims.exp);
    }
    Ok(expiry)
}

fn signature(key: &SigningKey, unix: u64, path: &str, body: &[u8]) -> Result<String> {
    let ticks = unix
        .checked_add(11_644_473_600)
        .and_then(|v| v.checked_mul(10_000_000))
        .context("invalid Xbox signature timestamp")?;
    let mut payload = Zeroizing::new(Vec::new());
    for part in [
        &1_u32.to_be_bytes()[..],
        &ticks.to_be_bytes()[..],
        b"POST",
        path.as_bytes(),
        b"",
        body,
    ] {
        payload.extend_from_slice(part);
        payload.push(0);
    }
    let sig: Signature = key.sign(&payload);
    let mut header = Vec::with_capacity(76);
    header.extend_from_slice(&1_u32.to_be_bytes());
    header.extend_from_slice(&ticks.to_be_bytes());
    header.extend_from_slice(&sig.to_bytes());
    Ok(STANDARD.encode(header))
}

fn secret_json(mut value: Value) -> Result<Zeroizing<Vec<u8>>> {
    let result = serde_json::to_vec(&value);
    fn clear(value: &mut Value) {
        match value {
            Value::String(s) => s.zeroize(),
            Value::Array(a) => a.iter_mut().for_each(clear),
            Value::Object(o) => o.values_mut().for_each(clear),
            _ => (),
        }
    }
    clear(&mut value);
    Ok(Zeroizing::new(result?))
}

