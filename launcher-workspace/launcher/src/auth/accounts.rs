//! Account manager: only public profile metadata crosses the launcher UI boundary.
//! The existing unscoped record remains the CLI's default. Additional sessions
//! live in a separate, atomically replaced, OS-protected record.
use super::{OnlineAuth, Provider, ProviderKind, SignInUi, StoredSession, Store, Session,
    Identity, acquire_with_ui, auth_client, store::PlatformStore};
use anyhow::{Context, Result, ensure};
use reqwest::blocking::Client;
use serde::{Deserialize, Serialize};
use std::{collections::HashSet, fs::{self, File}, path::Path};

const MAX_ACCOUNTS: usize = 12;
const SCOPE: &str = "-accounts-v1";

#[derive(Serialize)]
pub struct AccountSummary {
    pub id: String,
    pub name: String,
}

#[derive(Serialize)]
pub struct AccountList {
    pub accounts: Vec<AccountSummary>,
    pub selected: Option<String>,
    #[serde(skip)]
    pub(crate) selected_skin_sha256: Option<String>,
}

#[derive(Default, Deserialize, Serialize)]
#[serde(deny_unknown_fields)]
struct Vault {
    selected: Option<String>,
    sessions: Vec<StoredSession>,
}

fn uuid(id: &str) -> Result<String> {
    ensure!(id.len() == 32 && id.bytes().all(|b| b.is_ascii_hexdigit()),
        "invalid Minecraft account UUID");
    ensure!(id.bytes().any(|b| b != b'0'), "invalid Minecraft account UUID");
    Ok(id.to_ascii_lowercase())
}

fn check_session(session: &StoredSession, identity: &Identity, binding: Option<&str>) -> Result<String> {
    ensure!(&session.issuer == identity, "account uses a different authentication registration");
    ensure!(session.binding.as_deref() == binding, "account uses a different authentication protocol");
    session.game.validate()?;
    ensure!(!session.refresh_token.is_empty(), "stored refresh token is empty");
    uuid(&session.game.id)
}

impl Vault {
    fn validate(&self, provider: &dyn Provider) -> Result<()> {
        ensure!(self.sessions.len() <= MAX_ACCOUNTS, "too many saved accounts");
        let binding = provider.session_binding();
        let mut ids = HashSet::new();
        for session in &self.sessions {
            ensure!(ids.insert(check_session(session, provider.identity(), binding.as_deref())?),
                "duplicate protected account");
        }
        if let Some(id) = &self.selected {
            ensure!(*id == uuid(id)?, "invalid selected account");
        }
        Ok(())
    }

    fn summary(&self, legacy: Option<&StoredSession>) -> AccountList {
        let mut accounts = Vec::new();
        if let Some(session) = legacy {
            accounts.push(AccountSummary {
                id: session.game.id.to_ascii_lowercase(),
                name: session.game.name.clone(),
            });
        }
        for session in &self.sessions {
            let id = session.game.id.to_ascii_lowercase();
            if !accounts.iter().any(|entry| entry.id == id) {
                accounts.push(AccountSummary { id, name: session.game.name.clone() });
            }
        }
        let selected = self.selected.clone()
            .filter(|id| accounts.iter().any(|entry| &entry.id == id));
        let selected_skin_sha256 = selected.as_ref().and_then(|id| {
            legacy.into_iter().chain(self.sessions.iter())
                .find(|session| session.game.id.eq_ignore_ascii_case(id))
                .and_then(|session| session.game.skin_sha256.clone())
        });
        AccountList { accounts, selected, selected_skin_sha256 }
    }
}

fn stores(root: &Path, provider: &dyn Provider) -> Result<(PlatformStore, PlatformStore)> {
    Ok((PlatformStore::new(root, provider.identity())?,
        PlatformStore::new_scoped(root, provider.identity(), SCOPE)?))
}

fn read_vault(store: &PlatformStore, provider: &dyn Provider) -> Result<Option<Vault>> {
    let record: Option<Vault> = store.load_record()?;
    if let Some(vault) = &record {
        vault.validate(provider)?;
    }
    Ok(record)
}

fn legacy_session(store: &PlatformStore, provider: &dyn Provider) -> Result<Option<StoredSession>> {
    let saved = store.load()?;
    if let Some(session) = &saved {
        check_session(session, provider.identity(), provider.session_binding().as_deref())?;
    }
    Ok(saved)
}

fn load_state(root: &Path, provider: &dyn Provider) -> Result<(PlatformStore, PlatformStore, Option<StoredSession>, Vault)> {
    let (legacy_store, vault_store) = stores(root, provider)?;
    let legacy = legacy_session(&legacy_store, provider)?;
    let vault = read_vault(&vault_store, provider)?.unwrap_or_else(|| Vault {
        selected: legacy.as_ref().map(|session| session.game.id.to_ascii_lowercase()),
        sessions: Vec::new(),
    });
    Ok((legacy_store, vault_store, legacy, vault))
}

fn gui_provider() -> Result<OnlineAuth> {
    OnlineAuth::configure(ProviderKind::Legacy, SignInUi::Auto)?.context("Microsoft sign-in unavailable")
}

// Same lock used by the existing Play/Trial path. A second launcher cannot
// modify accounts while a game or another sign-in owns the data directory.
fn lock(root: &Path) -> Result<File> {
    fs::create_dir_all(root)?;
    let lock = File::options().read(true).write(true).create(true).truncate(false)
        .open(root.join("launcher.lock"))?;
    lock.try_lock().context("another launcher process is using this data directory")?;
    Ok(lock)
}

pub fn list_accounts(root: &Path) -> Result<AccountList> {
    let auth = gui_provider()?;
    let root = if root.try_exists()? { dunce::canonicalize(root)? } else {
        return Ok(AccountList { accounts: Vec::new(), selected: None, selected_skin_sha256: None });
    };
    let (_, _, legacy, vault) = load_state(&root, auth.0.as_ref())?;
    Ok(vault.summary(legacy.as_ref()))
}

pub fn select_account(root: &Path, id: &str) -> Result<()> {
    let id = uuid(id)?;
    let auth = gui_provider()?;
    let _lock = lock(root)?;
    let root = dunce::canonicalize(root)?;
    let (_, store, legacy, mut vault) = load_state(&root, auth.0.as_ref())?;
    ensure!(vault.summary(legacy.as_ref()).accounts.iter().any(|entry| entry.id == id),
        "account is not saved");
    vault.selected = Some(id);
    store.save_record(&vault)
}

pub fn forget_account(root: &Path, id: &str) -> Result<()> {
    let id = uuid(id)?;
    let auth = gui_provider()?;
    let _lock = lock(root)?;
    let root = dunce::canonicalize(root)?;
    let (legacy_store, store, legacy, mut vault) = load_state(&root, auth.0.as_ref())?;
    let is_legacy = legacy.as_ref().is_some_and(|session| session.game.id.eq_ignore_ascii_case(&id));
    let before = vault.sessions.len();
    vault.sessions.retain(|session| !session.game.id.eq_ignore_ascii_case(&id));
    ensure!(is_legacy || before != vault.sessions.len(), "account is not saved");
    if vault.selected.as_deref() == Some(id.as_str()) {
        vault.selected = None;
    }
    // The explicit forget is the only manager operation that removes the old
    // unscoped record. No other account is implicitly selected.
    // Publish the account-list mutation first. If it fails, retain the old
    // credentials. If removal then fails, the legacy account remains listed
    // (unselected), and the caller receives an error rather than false success.
    store.save_record(&vault)?;
    if is_legacy {
        legacy_store.remove().context("account selection saved, but the legacy credential could not be removed")?;
    }
    Ok(())
}

/// Must run on the main thread of the account-add subprocess: the existing
/// Windows provider creates its own native event loop.
pub fn add_account(root: &Path) -> Result<()> {
    let _lock = lock(root)?;
    add_during_play(root).map(|_| ())
}

// Also called by the owning Play process while it holds launcher.lock.
pub(super) fn add_during_play(root: &Path) -> Result<Session> {
    let auth = gui_provider()?;
    let provider = auth.0.as_ref();
    let root = dunce::canonicalize(root)?;
    let (legacy_store, store, legacy, mut vault) = load_state(&root, provider)?;
    let client = auth_client()?;
    provider.prepare(&root)?;
    let mut tokens = provider.sign_in(&client)?;
    let game = provider.game_session(&client, &tokens)?;
    let refresh_token = tokens.refresh_token.take().filter(|token| !token.is_empty())
        .context("Microsoft did not issue a refresh token")?;
    let session = StoredSession { issuer: provider.identity().clone(), binding: provider.session_binding(),
        refresh_token, game };
    let id = check_session(&session, provider.identity(), provider.session_binding().as_deref())?;
    let active = session.game.session();
    // A failed/declined sign-in never reaches any session write. An explicit
    // successful re-add of the same profile updates only that profile.
    if legacy.as_ref().is_some_and(|old| old.game.id.eq_ignore_ascii_case(&id)) {
        legacy_store.save(&session)?;
        vault.sessions.retain(|old| !old.game.id.eq_ignore_ascii_case(&id));
    } else {
        vault.sessions.retain(|old| !old.game.id.eq_ignore_ascii_case(&id));
        ensure!(vault.sessions.len() < MAX_ACCOUNTS, "too many saved accounts");
        vault.sessions.push(session);
    }
    vault.selected = Some(id);
    store.save_record(&vault)?;
    Ok(active)
}

// A scope guard ensures even a successful interactive sign-in for a different
// profile cannot overwrite an explicitly requested account.
struct ExactStore<'a> {
    inner: &'a dyn Store,
    id: &'a str,
}
impl Store for ExactStore<'_> {
    fn load(&self) -> Result<Option<StoredSession>> {
        let saved = self.inner.load()?.context("selected account is no longer saved")?;
        ensure!(saved.game.id.eq_ignore_ascii_case(self.id), "selected account does not match saved profile");
        Ok(Some(saved))
    }
    fn save(&self, session: &StoredSession) -> Result<()> {
        ensure!(session.game.id.eq_ignore_ascii_case(self.id),
            "sign-in returned a different Minecraft account; add it separately");
        self.inner.save(session)
    }
}

struct VaultStore<'a> {
    store: &'a PlatformStore,
    provider: &'a dyn Provider,
    id: &'a str,
}
impl Store for VaultStore<'_> {
    fn load(&self) -> Result<Option<StoredSession>> {
        let vault = read_vault(self.store, self.provider)?.context("account store is missing")?;
        Ok(vault.sessions.into_iter().find(|session| session.game.id.eq_ignore_ascii_case(self.id)))
    }
    fn save(&self, session: &StoredSession) -> Result<()> {
        let vault = read_vault(self.store, self.provider)?.context("account store is missing")?;
        ensure!(check_session(session, self.provider.identity(), self.provider.session_binding().as_deref())? == self.id,
            "sign-in returned a different Minecraft account");
        ensure!(vault.sessions.iter().any(|old| old.game.id.eq_ignore_ascii_case(self.id)), "selected account is no longer saved");
        // Borrow the replacement for serialization without cloning credentials.
        #[derive(Serialize)]
        struct Record<'a> { selected: &'a Option<String>, sessions: Vec<&'a StoredSession> }
        let sessions = vault.sessions.iter().map(|old| {
            if old.game.id.eq_ignore_ascii_case(self.id) { session } else { old }
        }).collect();
        self.store.save_record(&Record { selected: &vault.selected, sessions })
    }
}

fn selected_unexpired_game(
    selected: &StoredSession,
    id: &str,
    identity: &Identity,
    binding: Option<&str>,
    unix_now: u64,
) -> Result<Session> {
    ensure!(check_session(selected, identity, binding)? == id, "saved account no longer matches selection");
    ensure!(selected.game.expires_at > unix_now.saturating_add(super::REFRESH_MARGIN),
        "cached Minecraft game session expired; sign in separately using Accounts or clean Play");
    // This contains only a Minecraft game session, never a Microsoft refresh token.
    Ok(selected.game.session())
}

pub(super) fn cached_game_for_mods(provider: &dyn Provider, root: &Path, id: &str) -> Result<Session> {
    let id = uuid(id)?;
    let (_, _, legacy, vault) = load_state(root, provider)?;
    let stored = legacy.as_ref().filter(|entry| entry.game.id.eq_ignore_ascii_case(&id))
        .or_else(|| vault.sessions.iter().find(|entry| entry.game.id.eq_ignore_ascii_case(&id)))
        .context("selected Minecraft account is not saved")?;
    selected_unexpired_game(stored, &id, provider.identity(), provider.session_binding().as_deref(), super::now()?)
}

pub(super) fn session(provider: &dyn Provider, root: &Path, client: &Client, id: &str, reauthenticate: bool, interactive: bool) -> Result<Session> {
    let id = uuid(id)?;
    // Caller holds the standard launcher lock; no cross-process lost updates.
    let (legacy_store, store, legacy, vault) = load_state(root, provider)?;
    let scoped = VaultStore { store: &store, provider, id: &id };
    let inner: &dyn Store = if legacy.as_ref().is_some_and(|old| old.game.id.eq_ignore_ascii_case(&id)) {
        &legacy_store
    } else {
        ensure!(vault.sessions.iter().any(|old| old.game.id.eq_ignore_ascii_case(&id)), "selected account is not saved");
        &scoped
    };
    let exact = ExactStore { inner, id: &id };
    acquire_with_ui(provider, &exact, client, reauthenticate, interactive, |tokens| provider.game_session(client, tokens))
}

#[cfg(test)]
mod tests {
    use super::*;
    use super::super::CachedGame;
    use std::cell::RefCell;

    #[derive(Default)]
    struct MemoryStore(RefCell<Option<Vec<u8>>>);
    impl Store for MemoryStore {
        fn load(&self) -> Result<Option<StoredSession>> {
            self.0.borrow().as_ref().map(|bytes| serde_json::from_slice(bytes))
                .transpose().map_err(Into::into)
        }
        fn save(&self, session: &StoredSession) -> Result<()> {
            self.0.replace(Some(serde_json::to_vec(session)?));
            Ok(())
        }
    }

    fn fixture(id: &str) -> StoredSession {
        StoredSession {
            issuer: Identity { provider: ProviderKind::Legacy, application_id: "fixture-app".into() },
            binding: None, refresh_token: "fixture-refresh".into(),
            game: CachedGame { skin_sha256: None, id: id.into(), name: "Tester".into(), access_token: "fixture-game".into(), expires_at: 100 },
        }
    }

    #[test]
    fn modded_play_uses_only_the_exact_unexpired_game_session() -> Result<()> {
        let id = "0123456789abcdef0123456789abcdef";
        let wrong = "fedcba9876543210fedcba9876543210";
        let mut row = fixture(id);
        row.game.expires_at = 400;
        let game = selected_unexpired_game(&row, id, &row.issuer, None, 250)?;
        assert_eq!(game.id, id);
        assert_eq!(game.access_token, "fixture-game");
        assert_ne!(game.access_token, row.refresh_token);
        assert!(selected_unexpired_game(&row, wrong, &row.issuer, None, 250).is_err());
        assert!(selected_unexpired_game(&row, id, &row.issuer, None, 280).is_err());
        assert!(selected_unexpired_game(&row, id, &row.issuer, Some("other-binding"), 250).is_err());
        Ok(())
    }

    #[test]
    fn skin_face_selection_is_exact_and_not_exported() {
        let first = "0123456789abcdef0123456789abcdef";
        let second = "fedcba9876543210fedcba9876543210";
        let mut legacy = fixture(first);
        let hash = "a".repeat(64);
        legacy.game.skin_sha256 = Some(hash.clone());
        let mut vault = Vault { selected: Some(second.into()), sessions: vec![fixture(second)] };
        assert!(vault.summary(Some(&legacy)).selected_skin_sha256.is_none());
        vault.selected = Some(first.into());
        let list = vault.summary(Some(&legacy));
        assert_eq!(list.selected_skin_sha256.as_ref(), Some(&hash));
        assert!(!serde_json::to_string(&list).unwrap().contains(hash.as_str()));
        let old = serde_json::to_vec(&fixture(first).game).unwrap();
        assert!(serde_json::from_slice::<CachedGame>(&old).unwrap().skin_sha256.is_none());
    }

    #[test]
    fn public_metadata_excludes_tokens_and_validates_ids() -> Result<()> {
        let id = "0123456789abcdef0123456789abcdef";
        let other = "fedcba9876543210fedcba9876543210";
        let legacy = fixture(id);
        let vault = Vault { selected: Some(other.into()), sessions: vec![fixture(other)] };
        let list = vault.summary(Some(&legacy));
        assert_eq!(list.accounts.len(), 2);
        assert_eq!(list.selected.as_deref(), Some(other));
        let json = serde_json::to_string(&list)?;
        assert!(!json.contains("fixture-refresh") && !json.contains("fixture-game"));
        assert_eq!(uuid(&id.to_ascii_uppercase())?, id);
        for invalid in ["../account", "00000000000000000000000000000000", "123"] {
            assert!(uuid(invalid).is_err());
        }
        Ok(())
    }

    #[test]
    fn exact_scope_cannot_replace_selected_account() -> Result<()> {
        let id = "0123456789abcdef0123456789abcdef";
        let store = MemoryStore::default();
        store.save(&fixture(id))?;
        let exact = ExactStore { inner: &store, id };
        assert!(exact.save(&fixture("fedcba9876543210fedcba9876543210")).is_err());
        assert_eq!(exact.load()?.unwrap().game.id, id);
        Ok(())
    }

    #[test]
    fn protocol_binding_and_missing_selection_fail_closed() -> Result<()> {
        let id = "0123456789abcdef0123456789abcdef";
        let session = fixture(id);
        assert!(check_session(&session, &session.issuer, Some("different-binding")).is_err());
        let mut other = session.issuer.clone();
        other.application_id = "different-application".into();
        assert!(check_session(&session, &other, None).is_err());
        let vault = Vault {
            selected: Some("fedcba9876543210fedcba9876543210".into()),
            sessions: vec![session],
        };
        let list = vault.summary(None);
        assert_eq!(list.accounts.len(), 1);
        assert!(list.selected.is_none());
        Ok(())
    }

    #[cfg(windows)]
    #[test]
    fn multiple_sessions_round_trip_only_in_protected_record() -> Result<()> {
        let dir = tempfile::tempdir()?;
        let id = "0123456789abcdef0123456789abcdef";
        let other = "fedcba9876543210fedcba9876543210";
        let legacy = fixture(id);
        let legacy_store = PlatformStore::new(dir.path(), &legacy.issuer)?;
        let store = PlatformStore::new_scoped(dir.path(), &legacy.issuer, SCOPE)?;
        legacy_store.save(&legacy)?;
        let mut vault = Vault { selected: Some(other.into()), sessions: vec![fixture(other)] };
        store.save_record(&vault)?;
        let restored: Vault = store.load_record()?.context("missing fixture vault")?;
        assert_eq!(restored.summary(Some(&legacy)).accounts.len(), 2);
        assert_eq!(restored.selected.as_deref(), Some(other));
        for entry in fs::read_dir(dir.path().join("auth"))? {
            let bytes = fs::read(entry?.path())?;
            for marker in [b"fixture-refresh".as_slice(), b"fixture-game".as_slice()] {
                assert!(!bytes.windows(marker.len()).any(|part| part == marker));
            }
        }
        vault.sessions.clear();
        vault.selected = None;
        store.save_record(&vault)?;
        let restored: Vault = store.load_record()?.context("missing fixture vault")?;
        assert_eq!(restored.summary(Some(&legacy)).accounts.len(), 1);
        assert!(restored.selected.is_none());
        assert_eq!(legacy_store.load()?.unwrap().game.id, id);
        Ok(())
    }
}
