//! Gore's configurable Live / Xbox device / SISU authentication provider.
//! Protocol reference: Modrinth minecraft_auth.rs, commit 640319052be92fa2f43894f4d5b520a47a20b9b9.
#[cfg(windows)]
mod window;
mod xbox;

use super::{CachedGame, Identity, MicrosoftTokens, Provider, ProviderKind, SignInUi};
use anyhow::{Context, Result, bail, ensure};
use base64::{Engine, engine::general_purpose::URL_SAFE_NO_PAD};
use reqwest::{Url, blocking::Client};
use sha2::{Digest, Sha256};
use std::{
    cell::RefCell,
    io::{self, BufRead},
    net::{IpAddr, Ipv4Addr, Ipv6Addr, SocketAddr},
    path::Path,
    time::{Duration, Instant},
};
use tiny_http::{Header, Method, Request, Response, Server};
use zeroize::Zeroizing;

const SCOPE: &str = "service::user.auth.xboxlive.com::MBI_SSL";
// Public registration supplied for the launcher; paired values follow the pinned reference.
const CLIENT_ID: &str = "00000000402b5328";
const XBOX_TITLE_ID: &str = "1794566092";
const DESKTOP_REDIRECT: &str = "https://login.live.com/oauth20_desktop.srf";

struct Registration {
    identity: Identity,
    title_id: String,
    redirect: Url,
    callback: Option<SocketAddr>,
}

impl Registration {
    fn from_env() -> Result<Self> {
        Self::from_settings(
            optional_env("GORE_LEGACY_MICROSOFT_CLIENT_ID")?,
            optional_env("GORE_LEGACY_XBOX_TITLE_ID")?,
            optional_env("GORE_LEGACY_REDIRECT_URI")?,
        )
    }

    fn from_settings(
        client_id: Option<String>,
        title_id: Option<String>,
        redirect: Option<String>,
    ) -> Result<Self> {
        let identity = Identity::new(
            ProviderKind::Legacy,
            "GORE_LEGACY_MICROSOFT_CLIENT_ID",
            client_id.unwrap_or_else(|| CLIENT_ID.into()),
        )?;
        let bundled = identity.application_id == CLIENT_ID;
        let title_id = title_id
            .or_else(|| bundled.then(|| XBOX_TITLE_ID.into()))
            .context("set GORE_LEGACY_XBOX_TITLE_ID for the custom application ID")?;
        ensure!(
            title_id.parse::<u32>().is_ok_and(|id| id > 0),
            "the Xbox title ID must be a nonzero decimal u32"
        );
        let value = redirect
            .or_else(|| bundled.then(|| DESKTOP_REDIRECT.into()))
            .context("set GORE_LEGACY_REDIRECT_URI for the custom application ID")?;
        let (redirect, callback) = if value == DESKTOP_REDIRECT {
            (Url::parse(DESKTOP_REDIRECT)?, None)
        } else {
            let (redirect, callback) = loopback(&value)?;
            (redirect, Some(callback))
        };
        Ok(Self {
            identity,
            title_id,
            redirect,
            callback,
        })
    }

    fn binding(&self) -> String {
        // Changing title/redirect/protocol cannot silently reuse or refresh old sessions.
        let digest = Sha256::digest(format!(
            "sisu-v1\n{}\n{}\nWin32\n10.16.0\n{SCOPE}",
            self.title_id, self.redirect
        ));
        format!("sisu-v1-{digest:x}")
    }
}

fn optional_env(variable: &str) -> Result<Option<String>> {
    match std::env::var(variable).or_else(|e| match e { std::env::VarError::NotPresent => std::env::var(variable.replacen("GORE_", "WIPED_", 1)), _ => Err(e) }) {
        Ok(value) => Ok(Some(value)),
        Err(std::env::VarError::NotPresent) => Ok(None),
        Err(error) => Err(error).with_context(|| format!("read {variable}")),
    }
}

struct Endpoints {
    device: String,
    authenticate: String,
    token: String,
    authorize: String,
    xsts: String,
    minecraft: String,
}

impl Default for Endpoints {
    fn default() -> Self {
        Self {
            device: "https://device.auth.xboxlive.com/device/authenticate".into(),
            authenticate: "https://sisu.xboxlive.com/authenticate".into(),
            token: "https://login.live.com/oauth20_token.srf".into(),
            authorize: "https://sisu.xboxlive.com/authorize".into(),
            xsts: "https://xsts.auth.xboxlive.com/xsts/authorize".into(),
            minecraft: "https://api.minecraftservices.com".into(),
        }
    }
}

pub(super) struct Legacy {
    ui: SignInUi,
    registration: Registration,
    endpoints: Endpoints,
    device: RefCell<Option<xbox::Device>>,
}

impl Legacy {
    pub(super) fn new(ui: SignInUi) -> Result<Self> {
        Ok(Self {
            ui,
            registration: Registration::from_env()?,
            endpoints: Endpoints::default(),
            device: RefCell::new(None),
        })
    }

    fn with_device<T>(&self, f: impl FnOnce(&mut xbox::Device) -> Result<T>) -> Result<T> {
        let mut device = self.device.borrow_mut();
        f(device
            .as_mut()
            .context("initialize protected authentication storage before signing in")?)
    }
}

impl Provider for Legacy {
    fn identity(&self) -> &Identity {
        &self.registration.identity
    }
    fn prepare(&self, root: &Path) -> Result<()> {
        *self.device.borrow_mut() = Some(xbox::Device::open(root, &self.registration)?);
        Ok(())
    }
    fn session_binding(&self) -> Option<String> {
        Some(self.registration.binding())
    }

    fn sign_in(&self, client: &Client) -> Result<MicrosoftTokens> {
        self.sign_in_with(client, |authorize, state| {
            #[cfg(windows)]
            if self.ui == SignInUi::Auto {
                eprintln!("Opening Microsoft sign-in. Finish signing in in the Gore Client window.");
                return window::sign_in(authorize, state);
            }
            eprintln!("Sign in in your web browser:\n{authorize}");
            eprintln!(
                "After signing in, copy the full https://login.live.com/oauth20_desktop.srf return URL from your browser and paste it here, then press Enter:"
            );
            read_desktop_code(io::stdin().lock(), state)
        })
    }

    fn refresh(&self, client: &Client, token: &str) -> Result<Option<MicrosoftTokens>> {
        self.with_device(|device| {
            device.refresh(client, &self.registration, &self.endpoints, token)
        })
    }
    fn game_session(&self, client: &Client, tokens: &MicrosoftTokens) -> Result<CachedGame> {
        self.with_device(|device| {
            device.complete(client, &self.registration, &self.endpoints, tokens)
        })
    }
    fn xbox_ticket_prefix(&self) -> &'static str {
        "t="
    }
}

impl Legacy {
    fn sign_in_with(
        &self,
        client: &Client,
        desktop_code: impl FnOnce(&str, &str) -> Result<Zeroizing<String>>,
    ) -> Result<MicrosoftTokens> {
        let server = self
            .registration
            .callback
            .map(|callback| {
                Server::http(callback).map_err(|error| {
                    anyhow::anyhow!("bind the Microsoft sign-in callback: {error}")
                })
            })
            .transpose()?;
        let verifier = Zeroizing::new(random_value()?);
        let state = Zeroizing::new(random_value()?);
        let challenge = URL_SAFE_NO_PAD.encode(Sha256::digest(verifier.as_bytes()));
        let (session_id, authorize) = self.with_device(|device| {
            device.begin(
                client,
                &self.registration,
                &self.endpoints,
                &challenge,
                &state,
            )
        })?;
        let code = match &server {
            Some(server) => {
                eprintln!("Sign in in your web browser:\n{authorize}");
                if self.ui == SignInUi::Auto && webbrowser::open(authorize.as_str()).is_err() {
                    eprintln!(
                        "Could not open your browser. Open the sign-in link above to continue."
                    );
                }
                self.await_code(server, &state)?
            }
            None => desktop_code(authorize.as_str(), &state)?,
        };
        drop(server);
        self.with_device(|device| {
            device.code(
                client,
                &self.registration,
                &self.endpoints,
                &code,
                &verifier,
                session_id,
            )
        })
    }

    fn await_code(&self, server: &Server, state: &str) -> Result<Zeroizing<String>> {
        let deadline = Instant::now() + Duration::from_secs(300);
        let redirect = &self.registration.redirect;
        let host = format!(
            "{}:{}",
            redirect.host_str().context("callback has no host")?,
            self.registration
                .callback
                .context("loopback sign-in has no callback address")?
                .port()
        );
        while Instant::now() < deadline {
            let Some(request) =
                server.recv_timeout(deadline.saturating_duration_since(Instant::now()))?
            else {
                break;
            };
            let result = if request.method() == &Method::Get
                && request.headers().iter().any(|entry| {
                    entry.field.equiv("Host") && entry.value.as_str().eq_ignore_ascii_case(&host)
                }) {
                parse_callback(request.url(), redirect.path(), state)
            } else {
                Callback::Invalid
            };
            match result {
                Callback::Code(code) => {
                    reply(
                        request,
                        200,
                        "Microsoft sign-in response received. Return to Gore Client.",
                    );
                    return Ok(code);
                }
                Callback::Declined => {
                    reply(
                        request,
                        200,
                        "Microsoft sign-in was declined. Return to Gore Client.",
                    );
                    bail!("Microsoft sign-in was declined");
                }
                Callback::Invalid => reply(request, 400, "Invalid sign-in response for Gore Client."),
            }
        }
        bail!("Microsoft sign-in timed out")
    }
}

fn loopback(value: &str) -> Result<(Url, SocketAddr)> {
    let url = Url::parse(value).context("read the legacy Microsoft redirect URI")?;
    let ip = match url.host_str() {
        Some("127.0.0.1" | "localhost") => IpAddr::V4(Ipv4Addr::LOCALHOST),
        Some("[::1]") => IpAddr::V6(Ipv6Addr::LOCALHOST),
        _ => bail!("the legacy Microsoft callback must use a loopback host"),
    };
    ensure!(
        url.scheme() == "http"
            && url.username().is_empty()
            && url.password().is_none()
            && url.query().is_none()
            && url.fragment().is_none(),
        "the legacy Microsoft callback must be an HTTP loopback URI without credentials, query or fragment"
    );
    let port = url
        .port()
        .filter(|port| *port != 0)
        .context("register and supply an explicit callback port")?;
    Ok((url, SocketAddr::new(ip, port)))
}

fn random_value() -> Result<String> {
    let mut bytes = Zeroizing::new([0; 32]);
    getrandom::fill(&mut *bytes)
        .map_err(|error| anyhow::anyhow!("generate OAuth proof: {error}"))?;
    Ok(URL_SAFE_NO_PAD.encode(bytes.as_slice()))
}

enum Callback {
    Code(Zeroizing<String>),
    Declined,
    Invalid,
}

fn parse_callback(target: &str, path: &str, state: &str) -> Callback {
    if !target.starts_with('/') || target.starts_with("//") || target.len() > 8192 {
        return Callback::Invalid;
    }
    let Ok(url) = Url::parse(&format!("http://localhost{target}")) else {
        return Callback::Invalid;
    };
    if url.path() != path || url.fragment().is_some() {
        return Callback::Invalid;
    }
    parse_callback_parameters(&url, state)
}

fn read_desktop_code(input: impl BufRead, state: &str) -> Result<Zeroizing<String>> {
    let mut returned = Zeroizing::new(Vec::new());
    input.take(8193).read_until(b'\n', &mut returned)?;
    ensure!(
        !returned.is_empty() && returned.len() <= 8192,
        "Microsoft return URL is empty or too long; sign in again"
    );
    let value = std::str::from_utf8(&returned)
        .context("Microsoft return URL is not UTF-8")?
        .trim();
    match parse_desktop_callback(value, state) {
        Callback::Code(code) => Ok(code),
        Callback::Declined => bail!("Microsoft sign-in was declined"),
        Callback::Invalid => bail!("invalid Microsoft return URL or sign-in state; sign in again"),
    }
}

fn parse_desktop_callback(value: &str, state: &str) -> Callback {
    if value.len() > 8192 || value.chars().any(char::is_whitespace) {
        return Callback::Invalid;
    }
    let Ok(url) = Url::parse(value) else {
        return Callback::Invalid;
    };
    if url.scheme() != "https"
        || url.host_str() != Some("login.live.com")
        || !url.username().is_empty()
        || url.password().is_some()
        || url.port().is_some()
        || url.path() != "/oauth20_desktop.srf"
        || url.fragment().is_some()
    {
        return Callback::Invalid;
    }
    parse_callback_parameters(&url, state)
}

fn parse_callback_parameters(url: &Url, state: &str) -> Callback {
    let (mut returned_state, mut code, mut error) = (None, None, None);
    for (key, value) in url.query_pairs() {
        let slot = match key.as_ref() {
            "state" => &mut returned_state,
            "code" => &mut code,
            "error" => &mut error,
            _ => continue,
        };
        if slot.replace(Zeroizing::new(value.into_owned())).is_some() {
            return Callback::Invalid;
        }
    }
    if returned_state.as_ref().map(|value| value.as_str()) != Some(state) {
        return Callback::Invalid;
    }
    match (code, error) {
        (Some(code), None) if !code.is_empty() => Callback::Code(code),
        (None, Some(_)) => Callback::Declined,
        _ => Callback::Invalid,
    }
}

fn reply(request: Request, status: u16, message: &str) {
    let no_store = Header::from_bytes("Cache-Control", "no-store").expect("valid HTTP header");
    let no_referer =
        Header::from_bytes("Referrer-Policy", "no-referrer").expect("valid HTTP header");
    let _ = request.respond(
        Response::from_string(message)
            .with_status_code(status)
            .with_header(no_store)
            .with_header(no_referer),
    );
}

