mod legacy;
mod accounts;
pub(crate) mod live;
mod minecraft;
mod modern;
mod store;

use anyhow::{Context, Result, ensure};
use clap::ValueEnum;
use reqwest::{
    StatusCode,
    blocking::{Client, Response},
    redirect::Policy,
};
use serde::{Deserialize, Serialize};
use std::{
    path::Path,
    time::{Duration, SystemTime, UNIX_EPOCH},
};
use zeroize::Zeroize;
pub use accounts::{list_accounts, select_account, forget_account, add_account};

const REFRESH_MARGIN: u64 = 120;

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, ValueEnum)]
pub enum SignInUi {
    /// Open a Microsoft sign-in window on Windows, or the browser for loopback callbacks.
    #[default]
    Auto,
    /// Print the sign-in link and accept a pasted desktop return URL.
    Manual,
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Deserialize, Serialize, ValueEnum)]
#[serde(rename_all = "lowercase")]
pub enum ProviderKind {
    Modern,
    #[default]
    Legacy,
    /// Exercise the game launcher with Minecraft's built-in local demo.
    Mock,
}

impl ProviderKind {
    fn label(self) -> &'static str {
        match self {
            Self::Modern => "modern",
            Self::Legacy => "legacy",
            Self::Mock => "mock",
        }
    }
}

#[derive(Clone, PartialEq, Eq, Deserialize, Serialize)]
struct Identity {
    provider: ProviderKind,
    application_id: String,
}

impl Identity {
    fn from_env(provider: ProviderKind, variable: &str) -> Result<Self> {
        let application_id = std::env::var(variable).or_else(|e| match e { std::env::VarError::NotPresent => std::env::var(variable.replacen("GORE_", "WIPED_", 1)), _ => Err(e) })
            .with_context(|| format!("set {variable} to an application ID authorized for Gore"))?;
        Self::new(provider, variable, application_id)
    }

    fn new(provider: ProviderKind, variable: &str, application_id: String) -> Result<Self> {
        let bytes = application_id.as_bytes();
        let guid = bytes.len() == 36
            && bytes.iter().enumerate().all(|(i, byte)| {
                if [8, 13, 18, 23].contains(&i) {
                    *byte == b'-'
                } else {
                    byte.is_ascii_hexdigit()
                }
            });
        let live_id = provider == ProviderKind::Legacy
            && bytes.len() == 16
            && bytes.iter().all(u8::is_ascii_hexdigit);
        ensure!(
            guid || live_id,
            "{variable} is not a valid Microsoft application ID"
        );
        Ok(Self {
            provider,
            application_id: application_id.to_ascii_lowercase(),
        })
    }

    fn key(&self) -> String {
        format!("{}-{}", self.provider.label(), self.application_id)
    }
}

#[derive(Deserialize)]
struct MicrosoftTokens {
    access_token: String,
    refresh_token: Option<String>,
}

impl Drop for MicrosoftTokens {
    fn drop(&mut self) {
        self.access_token.zeroize();
        self.refresh_token.zeroize();
    }
}

#[derive(Deserialize)]
struct OAuthError {
    error: String,
}

trait Provider {
    fn identity(&self) -> &Identity;
    fn prepare(&self, _root: &Path) -> Result<()> {
        Ok(())
    }
    fn session_binding(&self) -> Option<String> {
        None
    }
    fn game_session(&self, client: &Client, tokens: &MicrosoftTokens) -> Result<CachedGame> {
        minecraft::exchange(client, self, tokens)
    }
    fn sign_in(&self, client: &Client) -> Result<MicrosoftTokens>;
    /// A None result means the issuer rejected the refresh grant.
    fn refresh(&self, client: &Client, token: &str) -> Result<Option<MicrosoftTokens>>;
    fn xbox_ticket_prefix(&self) -> &'static str;
}

pub struct OnlineAuth(Box<dyn Provider>);

impl OnlineAuth {
    pub fn configure(kind: ProviderKind, ui: SignInUi) -> Result<Option<Self>> {
        let provider: Box<dyn Provider> = match kind {
            ProviderKind::Modern => Box::new(modern::Modern::new()?),
            ProviderKind::Legacy => Box::new(legacy::Legacy::new(ui)?),
            ProviderKind::Mock => return Ok(None),
        };
        Ok(Some(Self(provider)))
    }

    pub fn session(&self, root: &Path, reauthenticate: bool) -> Result<Session> {
        self.session_for_account(root, reauthenticate, None)
    }

    pub(crate) fn cached_game_for_mods(&self, root: &Path, id: &str) -> Result<Session> {
        accounts::cached_game_for_mods(self.0.as_ref(), root, id)
    }

    pub fn session_for_account(&self, root: &Path, reauthenticate: bool, account: Option<&str>) -> Result<Session> {
        let client = auth_client()?;
        let provider = self.0.as_ref();
        provider.prepare(root)?;
        if let Some(id) = account {
            return accounts::session(provider, root, &client, id, reauthenticate, true);
        }
        let store = store::PlatformStore::new(root, provider.identity())?;
        acquire(provider, &store, &client, reauthenticate, |tokens| {
            provider.game_session(&client, tokens)
        })
    }
}

fn auth_client() -> Result<Client> {
    Ok(Client::builder()
            .https_only(true)
            .redirect(Policy::none())
            .user_agent(concat!("Gore/", env!("CARGO_PKG_VERSION")))
            .connect_timeout(Duration::from_secs(15))
            .timeout(Duration::from_secs(30))
            .build()?)
}

#[derive(Deserialize, Serialize)]
struct CachedGame {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    skin_sha256: Option<String>,
    name: String,
    id: String,
    access_token: String,
    expires_at: u64,
}

impl CachedGame {
    fn validate(&self) -> Result<()> {
        ensure!(
            self.id.len() == 32
                && self.id.bytes().all(|byte| byte.is_ascii_hexdigit())
                && (1..=16).contains(&self.name.len())
                && self
                    .name
                    .bytes()
                    .all(|byte| byte.is_ascii_alphanumeric() || byte == b'_'),
            "unexpected Minecraft Java profile"
        );
        ensure!(
            !self.access_token.is_empty(),
            "Minecraft returned an empty access token"
        );
        Ok(())
    }

    fn session(&self) -> Session {
        // Minecraft 1.8.9 predates the "msa" value in its session type enum.
        Session {
            name: self.name.clone(),
            id: self.id.clone(),
            access_token: self.access_token.clone(),
            kind: "mojang",
        }
    }
}

impl Drop for CachedGame {
    fn drop(&mut self) {
        self.access_token.zeroize();
    }
}

#[derive(Deserialize, Serialize)]
struct StoredSession {
    issuer: Identity,
    #[serde(default)]
    binding: Option<String>,
    refresh_token: String,
    game: CachedGame,
}

impl Drop for StoredSession {
    fn drop(&mut self) {
        self.refresh_token.zeroize();
    }
}

trait Store {
    fn load(&self) -> Result<Option<StoredSession>>;
    fn save(&self, session: &StoredSession) -> Result<()>;
}

pub struct Session {
    pub name: String,
    pub id: String,
    pub access_token: String,
    pub kind: &'static str,
}

impl Session {
    pub fn demo() -> Self {
        Self {
            name: "Player".into(),
            id: "00000000000000000000000000000000".into(),
            access_token: "0".into(),
            kind: "legacy",
        }
    }
}

impl Drop for Session {
    fn drop(&mut self) {
        self.access_token.zeroize();
    }
}

fn acquire(
    provider: &dyn Provider,
    store: &dyn Store,
    client: &Client,
    reauthenticate: bool,
    exchange: impl Fn(&MicrosoftTokens) -> Result<CachedGame>,
) -> Result<Session> {
    acquire_with_ui(provider, store, client, reauthenticate, true, exchange)
}

#[derive(Debug)]
struct SignInRequired;

impl std::fmt::Display for SignInRequired {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("Microsoft sign-in required")
    }
}
impl std::error::Error for SignInRequired {}

fn acquire_with_ui(
    provider: &dyn Provider,
    store: &dyn Store,
    client: &Client,
    reauthenticate: bool,
    interactive: bool,
    exchange: impl Fn(&MicrosoftTokens) -> Result<CachedGame>,
) -> Result<Session> {
    let identity = provider.identity();
    if !reauthenticate && let Some(mut saved) = store.load()? {
        ensure!(
            &saved.issuer == identity,
            "stored session belongs to a different provider or application ID"
        );
        ensure!(
            saved.binding == provider.session_binding(),
            "stored session uses a different authentication protocol or registration configuration; use --reauthenticate"
        );
        saved.game.validate()?;
        ensure!(
            !saved.refresh_token.is_empty(),
            "stored refresh token is empty"
        );
        if saved.game.expires_at > now()?.saturating_add(REFRESH_MARGIN) {
            return Ok(saved.game.session());
        }
        if let Some(mut tokens) = provider.refresh(client, &saved.refresh_token)? {
            if let Some(rotated) = tokens.refresh_token.take() {
                ensure!(
                    !rotated.is_empty(),
                    "Microsoft returned an empty refresh token"
                );
                saved.refresh_token.zeroize();
                saved.refresh_token = rotated;
                // Preserve rotation even when the later Xbox or Minecraft request fails.
                store.save(&saved)?;
            }
            let game = exchange(&tokens)?;
            game.validate()?;
            ensure!(
                game.id.eq_ignore_ascii_case(&saved.game.id),
                "refreshed Minecraft profile differs from the saved profile"
            );
            saved.game = game;
            store.save(&saved)?;
            return Ok(saved.game.session());
        }
        eprintln!("Microsoft session expired. Sign in again to continue.");
    }
    if !interactive {
        return Err(SignInRequired.into());
    }
    let mut tokens = provider.sign_in(client)?;
    let game = exchange(&tokens)?;
    game.validate()?;
    let refresh_token = tokens
        .refresh_token
        .take()
        .filter(|token| !token.is_empty())
        .context("Microsoft did not issue a refresh token for the configured application")?;
    let session = StoredSession {
        issuer: identity.clone(),
        binding: provider.session_binding(),
        refresh_token,
        game,
    };
    store.save(&session)?;
    Ok(session.game.session())
}

fn now() -> Result<u64> {
    Ok(SystemTime::now().duration_since(UNIX_EPOCH)?.as_secs())
}

fn status(response: Response, step: &str) -> Result<Response> {
    ensure!(
        response.status().is_success(),
        "{step} failed ({})",
        response.status()
    );
    Ok(response)
}

fn refresh_response(response: Response) -> Result<Option<MicrosoftTokens>> {
    let code = response.status();
    if code.is_success() {
        return Ok(Some(response.json()?));
    }
    if code == StatusCode::BAD_REQUEST
        && response
            .json::<OAuthError>()
            .is_ok_and(|body| body.error == "invalid_grant")
    {
        return Ok(None);
    }
    anyhow::bail!("Microsoft token renewal failed ({code})")
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::cell::{Cell, RefCell};

    struct MockProvider {
        identity: Identity,
        refreshes: Cell<u32>,
        sign_ins: Cell<u32>,
        expired_grant: bool,
    }

    impl Provider for MockProvider {
        fn identity(&self) -> &Identity {
            &self.identity
        }

        fn sign_in(&self, _: &Client) -> Result<MicrosoftTokens> {
            self.sign_ins.set(self.sign_ins.get() + 1);
            Ok(MicrosoftTokens {
                access_token: "signed-in-microsoft".into(),
                refresh_token: Some("interactive-token".into()),
            })
        }

        fn refresh(&self, _: &Client, token: &str) -> Result<Option<MicrosoftTokens>> {
            assert_eq!(token, "old-refresh");
            self.refreshes.set(self.refreshes.get() + 1);
            Ok((!self.expired_grant).then(|| MicrosoftTokens {
                access_token: "renewed-microsoft".into(),
                refresh_token: Some("rotated-token".into()),
            }))
        }

        fn xbox_ticket_prefix(&self) -> &'static str {
            unreachable!("the mock supplies the Minecraft session directly")
        }
    }

    #[derive(Default)]
    struct MemoryStore(RefCell<Option<Vec<u8>>>);

    impl Store for MemoryStore {
        fn load(&self) -> Result<Option<StoredSession>> {
            self.0
                .borrow()
                .as_ref()
                .map(|bytes| serde_json::from_slice(bytes))
                .transpose()
                .map_err(Into::into)
        }

        fn save(&self, session: &StoredSession) -> Result<()> {
            self.0.replace(Some(serde_json::to_vec(session)?));
            Ok(())
        }
    }

    fn provider(kind: ProviderKind) -> MockProvider {
        MockProvider {
            identity: Identity {
                provider: kind,
                application_id: "fixture-app".into(),
            },
            refreshes: Cell::new(0),
            sign_ins: Cell::new(0),
            expired_grant: false,
        }
    }

    fn game(expires_at: u64, token: &str) -> CachedGame {
        CachedGame {
            skin_sha256: None,
            name: "Tester".into(),
            id: "0123456789abcdef0123456789abcdef".into(),
            access_token: token.into(),
            expires_at,
        }
    }

    fn saved(issuer: Identity, expires_at: u64) -> Result<MemoryStore> {
        let store = MemoryStore::default();
        store.save(&StoredSession {
            issuer,
            binding: None,
            refresh_token: "old-refresh".into(),
            game: game(expires_at, "old-game"),
        })?;
        Ok(store)
    }

    #[test]
    fn reuses_current_token_and_rejects_another_issuer_before_any_call() -> Result<()> {
        let modern = provider(ProviderKind::Modern);
        let legacy = provider(ProviderKind::Legacy);
        let store = saved(modern.identity.clone(), now()? + REFRESH_MARGIN + 120)?;
        let client = Client::new();
        let dummy_exchange =
            |_: &MicrosoftTokens| unreachable!("a current session needs no exchange");
        let session = acquire(&modern, &store, &client, false, dummy_exchange)?;
        assert_eq!(session.access_token, "old-game");
        assert!(acquire(&legacy, &store, &client, false, dummy_exchange).is_err());
        let mut different_app = provider(ProviderKind::Modern);
        different_app.identity.application_id = "different-app".into();
        assert!(acquire(&different_app, &store, &client, false, dummy_exchange).is_err());
        for provider in [modern, legacy, different_app] {
            assert_eq!(provider.refreshes.get(), 0);
            assert_eq!(provider.sign_ins.get(), 0);
        }
        Ok(())
    }

    #[test]
    fn refreshes_at_expiry_and_commits_rotation_before_failing_exchange() -> Result<()> {
        for kind in [ProviderKind::Modern, ProviderKind::Legacy] {
            let provider = provider(kind);
            let store = saved(provider.identity.clone(), 0)?;
            let result = acquire(&provider, &store, &Client::new(), false, |tokens| {
                assert_eq!(tokens.access_token, "renewed-microsoft");
                anyhow::bail!("simulated downstream failure")
            });
            assert!(result.is_err());
            assert_eq!(provider.refreshes.get(), 1);
            assert_eq!(provider.sign_ins.get(), 0);
            let persisted = store.load()?.context("session was lost")?;
            assert_eq!(persisted.refresh_token, "rotated-token");
            assert_eq!(persisted.game.access_token, "old-game");
        }
        Ok(())
    }

    #[test]
    fn silent_refresh_never_opens_sign_in() -> Result<()> {
        let mut provider = provider(ProviderKind::Legacy);
        provider.expired_grant = true;
        let store = saved(provider.identity.clone(), 0)?;
        let error = acquire_with_ui(&provider, &store, &Client::new(), false, false, |_| unreachable!()).err().unwrap();
        assert!(error.is::<SignInRequired>());
        assert_eq!(provider.sign_ins.get(), 0);
        Ok(())
    }

    #[test]
    fn rejected_refresh_reauthenticates_with_the_same_provider() -> Result<()> {
        let mut legacy = provider(ProviderKind::Legacy);
        legacy.expired_grant = true;
        let store = saved(legacy.identity.clone(), 0)?;
        let session = acquire(&legacy, &store, &Client::new(), false, |tokens| {
            assert_eq!(tokens.access_token, "signed-in-microsoft");
            Ok(game(now()? + 86400, "new-game"))
        })?;
        assert_eq!(session.access_token, "new-game");
        assert_eq!(legacy.refreshes.get(), 1);
        assert_eq!(legacy.sign_ins.get(), 1);
        let persisted = store.load()?.context("session was lost")?;
        assert!(persisted.issuer == legacy.identity);
        assert_eq!(persisted.refresh_token, "interactive-token");
        Ok(())
    }
}
