//! Future opt-in 1.7.10 managed Play route. No Trial or demo fallback.
use crate::{auth, minecraft::gore1710, process, staging, vendor_java};
use anyhow::{Context, Result, ensure};
use std::{fs::File, os::windows::fs::OpenOptionsExt, path::Path};
use windows_sys::Win32::Storage::FileSystem::FILE_FLAG_OPEN_REPARSE_POINT;

#[derive(clap::Args)]
pub(crate) struct Request {
    #[arg(long)]
    pub account: String,
    #[arg(long, default_value_t = 4096)]
    pub memory_mib: u16,
    #[arg(long)]
    pub trust_custom_mods: bool,
    /// Join this server right after the start, written as host or host:port.
    #[arg(long)]
    pub join: Option<String>,
    /// The Velox renderer. The launcher always asks for it, with and without the player's mods.
    #[cfg(feature = "gore-1710-celeritas-preview")]
    #[arg(long)]
    pub performance_preview: bool,
}

pub(crate) fn allowed_ui(_bundle: &Path, supervised: bool) -> bool {
    // This is only a capability hint. Play independently re-verifies the signed
    // active receipt and held installed slot before provisioning or account access.
    supervised
        && crate::pilot::load()
            .is_ok_and(|lane| matches!(lane.profile, crate::pilot::Root::Friends))

}

pub(crate) fn dispatch(executable: &Path, data: &Path, request: &Request) -> Result<()> {
    #[cfg(feature = "gore-1710-celeritas-preview")]
    let performance = request.performance_preview;
    #[cfg(not(feature = "gore-1710-celeritas-preview"))]
    let performance = false;
    ensure!((1024..=8192).contains(&request.memory_mib), "invalid 1.7.10 memory setting");
    ensure!(request.account.len() == 32 && request.account.bytes().all(|b| b.is_ascii_hexdigit())
        && request.account.bytes().any(|b| b != b'0'), "select a saved Minecraft Java account");
    // Do not create a game/cache directory, make a network call or choose a
    // provider until the exact managed app and package member are proven.
    crate::quick_join::arguments(request.join.as_deref())?;
    let active = staging::verify_1710_play(executable, data)?;
    let root = &active.data;
    #[cfg(feature = "gore-1710-stage04-private-qa")]
    ensure!(root.file_name() == Some(std::ffi::OsStr::new("GoreClient-Preview"))
        && !request.trust_custom_mods, "Private 1.7.10 QA requires the signed isolated preview profile and no custom mods");
    let global_lock = File::options().read(true).write(true).create(true).truncate(false)
        .share_mode(0).custom_flags(FILE_FLAG_OPEN_REPARSE_POINT).open(root.join("launcher.lock"))?;
    staging::validate_game_lock(&global_lock)?;
    // Match the original launcher/auth lock protocol, including account mutations.
    global_lock.try_lock().context("another Gore Client process is using this data directory")?;
    crate::housekeeping::start(root);
    #[cfg(feature = "gore-1710-stage04-private-qa")]
    let qa_licensed_session = {
        let provider = auth::OnlineAuth::configure(auth::ProviderKind::Legacy, auth::SignInUi::Auto)?
            .context("Private 1.7.10 QA requires a saved licensed Minecraft Java session")?;
        provider.cached_game_for_mods(root, &request.account)
            .map_err(|_| anyhow::anyhow!("No valid saved licensed account in this private profile; QA stopped without refreshing or signing in."))?
    };
    let embedded = crate::game_files::CLIENT_1710.read()?;
    let client = gore1710::vendor_http()?;
    #[cfg(feature = "gore-1710-celeritas-preview")]
    let (bundle, pylon) = if performance {
        let bundle = dunce::canonicalize(executable)?.parent().context("verified app folder missing")?.to_path_buf();
        crate::vendor_pylon::deny_bundled(&bundle)?;
        #[cfg(feature = "gore-1710-stage04-private-qa")]
        let candidate = crate::vendor_pylon::acquire_1710_qa_cached(root);
        #[cfg(not(feature = "gore-1710-stage04-private-qa"))]
        let candidate = crate::vendor_pylon::acquire(root);
        let pylon = candidate.context("Could not verify Pylon for 1.7.10 Celeritas.")?;
        (Some(bundle), Some(pylon))
    } else { (None, None) };
    #[cfg(feature = "gore-1710-celeritas-preview")]
    let install = if let (Some(bundle), Some(pylon)) = (&bundle, &pylon) {
        gore1710::prepare_preview(&client, root, embedded, bundle, pylon)
            .context("Unable to prepare 1.7.10 Celeritas.")?
    } else { gore1710::prepare(&client, root, embedded)? };
    #[cfg(not(feature = "gore-1710-celeritas-preview"))]
    let install = gore1710::prepare(&client, root, embedded)?;
    // Same official vendor Temurin runtime and held signed app slot for both renderer routes.
    #[cfg(feature = "gore-1710-stage04-private-qa")]
    let java = vendor_java::acquire_1710_qa_cached(root).context("Could not verify locally cached Java for Minecraft 1.7.10")?;
    #[cfg(feature = "gore-1710-stage04-private-qa")]
    let session = qa_licensed_session;
    #[cfg(not(feature = "gore-1710-stage04-private-qa"))]
    let (java, session) = {
        let java = vendor_java::acquire(root).context("Could not verify official Java for Minecraft 1.7.10")?;
        let provider = auth::OnlineAuth::configure(auth::ProviderKind::Legacy, auth::SignInUi::Auto)?
            .context("1.7.10 needs authorized Minecraft Play")?;
        let session = if request.trust_custom_mods {
            provider.cached_game_for_mods(root, &request.account).map_err(|_| {
                eprintln!("event=custom_mods_saved_session_needed");
                anyhow::anyhow!("Select a valid saved account before launching with mods.")
            })?
        } else {
            provider.session_for_account(root, false, Some(&request.account))
                .map_err(|_| anyhow::anyhow!("Microsoft account sign-in could not be completed."))?
        };
        (java, session)
    };
    ensure!(session.id.eq_ignore_ascii_case(&request.account) && !session.access_token.is_empty(),
        "selected Minecraft session did not verify");
    // Keep the signed app slot, exact native inputs, Java and launcher locks
    // alive until the dedicated Play owner has drained both game output pipes.
    if performance && request.trust_custom_mods { gore1710::carry_over_modded(root, &install.game); }
    let _snapshot = request.trust_custom_mods
        .then(|| crate::user_mods::stage_legacy(root, &install.game, gore1710::managed_mods(performance))).transpose()?;
    // The same settings everywhere: both versions, with and without the player's mods.
    #[cfg(not(feature = "gore-1710-stage04-private-qa"))]
    crate::shared_options::before_play(root, &install.game, crate::shared_options::Edition::Legacy);
    #[cfg(not(feature = "gore-1710-stage04-private-qa"))]
    crate::privacy::before_play(root, &install.game);
    #[cfg(feature = "gore-1710-stage04-private-qa")]
    gore1710::prepare_1710_qa_options(&install.game)?;
    let result = process::run_1710(&java.java(), &install, &session, performance, request.memory_mib, (!request.trust_custom_mods).then_some(root.as_path()), request.join.as_deref());
    drop(_snapshot);
    drop(install);
    drop(java);
    #[cfg(feature = "gore-1710-celeritas-preview")]
    drop(pylon);
    drop(global_lock);
    drop(active);
    result
}
