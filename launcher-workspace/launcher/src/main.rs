// The released launcher is a window, not a text program. Output still reaches whoever started it with pipes.
#![cfg_attr(all(not(test), any(feature = "gore-slide-preview", feature = "gore-bootstrap-owner-release")), windows_subsystem = "windows")]
mod auth;
mod download;
mod lighting_fixture;
mod minecraft;
mod performance;
mod process;
mod runtime;
mod user_mods;
mod official_packs;
#[cfg(all(windows, feature = "gore-future-1710"))]
mod gore1710_entry;
#[cfg(all(windows, feature = "gore-future-1710"))]
mod shared_options;
#[cfg(all(windows, feature = "gore-future-1710"))]
#[path = "bootstrap/pilot.rs"]
mod pilot;
#[cfg(all(windows, feature = "gore-future-1710"))]
#[path = "bootstrap/staging.rs"]
mod staging;
#[cfg(all(windows, feature = "gore-friends-vendor-jbr"))]
mod vendor_java;
#[cfg(all(windows, feature = "gore-friends-vendor-pylon"))]
mod vendor_pylon;
#[cfg(windows)]
mod privacy;
#[cfg(windows)]
#[path = "native.rs"]
mod window;
#[cfg(windows)]
mod update;
mod profile_upgrade;
#[cfg(windows)]
mod bootstrap_protocol;
#[cfg(windows)]
mod outer_update;
#[cfg(windows)]
mod reopen;
#[cfg(windows)]
mod release_cleanup;
#[cfg(windows)]
mod housekeeping;
mod quick_join;
#[cfg(windows)]
mod home;
mod game_files;
mod client_integrity;

use anyhow::{Context, Result, ensure};
use clap::{CommandFactory, Parser, Subcommand, ValueEnum};
use serde_json::json;
use std::{
    env,
    fs::{self, File},
    io::{BufRead, BufReader},
    path::{Path, PathBuf},
    time::Instant,
};

#[derive(Parser)]
#[command(about = "Gore Client launcher for Minecraft 1.8.9", version)]
struct Cli {
    #[arg(long, global = true, default_value = ".gore", env = "GORE_DATA_DIR")]
    data_dir: PathBuf,
    #[command(subcommand)]
    action: Action,
}

#[derive(clap::Args)]
struct Options {
    #[arg(long, help = "Use an existing Java 25 executable")]
    java: Option<PathBuf>,
    #[arg(
        long,
        help = "Gore Client JAR. Omitting it selects the vanilla baseline"
    )]
    mod_jar: Option<PathBuf>,
}

#[derive(clap::Args)]
struct Launch {
    #[command(flatten)]
    options: Options,
    #[arg(long, default_value_t = 1024, value_parser = clap::value_parser!(u32).range(512..=16384))]
    memory_mib: u32,
    #[arg(long, value_parser = clap::value_parser!(u32).range(1000..=200000))]
    capture_frames: Option<u32>,
    /// Disable individual features for a Performance launch or trial.
    #[arg(long, value_enum, value_delimiter = ',')]
    disable_optimization: Vec<Optimization>,
    /// Use the renderer's experimental compact vertex format for this launch.
    #[arg(long)]
    compact_vertices: bool,
    /// Enable adaptive OpenGL queue pacing with the given target depth. Requires Celeritas.
    #[arg(long, value_parser = clap::value_parser!(u8).range(1..=3))]
    frame_queue_limit: Option<u8>,
    /// Register the Windows game thread with the multimedia scheduler.
    #[arg(long)]
    windows_priority_boost: bool,
    /// Enable the experimental lighting module on an isolated copy of a world.
    #[arg(long, hide = true)]
    experimental_lighting: bool,
    /// Record garbage collection and allocation diagnostics for this session.
    #[arg(long)]
    diagnostics: bool,
    /// Add sampled render-thread phase timings to the diagnostics CSV.
    #[arg(long, requires = "diagnostics")]
    phase_diagnostics: bool,
    /// Enable one or more individually selectable performance experiments.
    #[arg(long = "experiment", value_enum, value_delimiter = ',')]
    experiments: Vec<TerrainExperiment>,
    /// Select a collector for controlled trials; omitted retains the historical Parallel GC trial.
    #[arg(long, value_enum)]
    gc_collector: Option<TrialCollector>,
    /// Initial heap in MiB for controlled trials; omitted retains 512 MiB.
    #[arg(long, value_parser = clap::value_parser!(u32).range(128..=16384))]
    initial_heap_mib: Option<u32>,
    /// Join this server right after the start, written as host or host:port.
    #[arg(long, value_parser = server_address)]
    join: Option<String>,
}

fn server_address(address: &str) -> std::result::Result<String, String> {
    quick_join::split(address).map(|_| address.trim().to_owned()).map_err(|e| e.to_string())
}

#[derive(Clone, Copy, ValueEnum)]
enum TrialCollector {
    Default,
    Parallel,
    G1,
    Zgc,
}

#[derive(Clone, Copy, PartialEq, Eq, ValueEnum)]
enum Optimization {
    Celeritas,
    HudBatching,
    NametagBatching,
    ModelBatching,
    EntityBatching,
    BlockEntityCulling,
    AtlasUploads,
    GlState,
    TerrainUploads,
    ModelScratch,
    Sarcio,
    AsyncLogger,
    DynamicFps,
}

#[derive(Clone, Copy, PartialEq, Eq, ValueEnum)]
enum PlayProfile {
    Standard,
    Performance,
    MaxFps,
    Experimental,
    /// Explicit native renderer request; refused until the complete native launch owner is integrated.
    NativeVulkan,
}

impl PlayProfile {
    /// Accept the old player launch arguments from existing shortcuts. Standard stays its own
    /// profile: the plain fallback without the renderer or performance modules.
    fn effective(self) -> Self {
        if self == Self::Performance { Self::MaxFps } else { self }
    }
}

#[derive(Clone, Copy, PartialEq, Eq, ValueEnum)]
enum TerrainExperiment {
    DirectTerrain,
    VerifyDirectTerrain,
    TerrainQuadMetadata,
    TerrainAxisNormals,
    TerrainIndirect,
    ChunkPrediction,
    ChunkCoalescing,
    ChunkAdmission,
    AdaptiveTerrainUploads,
    StagingStreamCopies,
    StagingDiagnostics,
    VisibilityDiagnostics,
    FrameQueueDiagnostics,
    PackedParticles,
    RelativeGlyphLayout,
    PackedGlyphs,
    ScoreOrder,
    TextWidths,
    CameraUnproject,
    HudJournal,
    TerrainSnapshot,
    TerrainSnapshotStone,
    TerrainSnapshotRetained,
    BulkEntity,
    RetainedGeometry,
    EntityRecords,
    StaticParts,
    ItemQuads,
    TabOrder,
    TabWidths,
    ChatText,
    AtlasPbo,
    AtlasPboDelta,
    FastCloudMesh,
    /// Negative CPU experiment, isolated licensed vanilla/Gore trials only.
    ExactFrustum,
    TerrainSnapshotOpaque,
    TerrainMeshReuse,
    ItemRuns,
    ArmorTextureIds,
    MipMemo,
    StatusIcons,
    AsciiWidths,
    ExpandedParticles,
    TerrainMeshRangePatch,
    PosePackets,
    WeatherColumns,
    GuiIconGeometry,
    SignLayout,
    WholeItemModel,
    WeatherGeometry,
    BeaconShell,
}

impl TerrainExperiment {
    fn property(self) -> &'static str {
        match self {
            Self::DirectTerrain => "-Dgore.performance.directTerrain=true",
            Self::VerifyDirectTerrain => "-Dgore.diagnostics.verifyDirectTerrain=true",
            Self::TerrainQuadMetadata => "-Dgore.performance.terrainQuadMetadata=true",
            Self::TerrainAxisNormals => "-Dgore.performance.terrainAxisNormals=true",
            Self::TerrainIndirect => "-Dgore.performance.terrainIndirect=true",
            Self::ChunkPrediction => "-Dgore.performance.chunkPrediction=true",
            Self::ChunkCoalescing => "-Dgore.performance.chunkCoalescing=true",
            Self::ChunkAdmission => "-Dgore.performance.chunkAdmission=true",
            Self::AdaptiveTerrainUploads => "-Dgore.performance.adaptiveTerrainUploads=true",
            Self::StagingStreamCopies => "-Dgore.performance.stagingStreamCopies=true",
            Self::StagingDiagnostics => "-Dgore.performance.stagingDiagnostics=true",
            Self::VisibilityDiagnostics => "-Dgore.performance.visibilityDiagnostics=true",
            Self::FrameQueueDiagnostics => "-Dgore.performance.frameQueueDiagnostics=true",
            Self::PackedParticles => "-Dgore.performance.p05PackedParticles=true",
            Self::RelativeGlyphLayout => "-Dgore.performance.p05RelativeGlyphLayout=true",
            Self::PackedGlyphs => "-Dgore.performance.p05PackedGlyphs=true",
            Self::ScoreOrder => "-Dgore.performance.p05ScoreOrder=true",
            Self::TextWidths => "-Dgore.performance.p05TextWidths=true",
            Self::CameraUnproject => "-Dgore.performance.p05CameraUnproject=true",
            Self::HudJournal => "-Dgore.performance.p05HudJournal=true",
            Self::TerrainSnapshot => "-Dgore.performance.terrainSnapshot=true",
            Self::TerrainSnapshotStone => "-Dgore.performance.terrainSnapshotStone=true",
            Self::TerrainSnapshotRetained => "-Dgore.performance.terrainSnapshotRetained=true",
            Self::BulkEntity => "-Dgore.performance.p04BulkEntity=true",
            Self::RetainedGeometry => "-Dgore.performance.p04RetainedGeometry=true",
            Self::EntityRecords => "-Dgore.performance.p04EntityRecords=true",
            Self::StaticParts => "-Dgore.performance.p04StaticParts=true",
            Self::ItemQuads => "-Dgore.performance.p04ItemQuads=true",
            Self::TabOrder => "-Dgore.performance.p05TabOrder=true",
            Self::TabWidths => "-Dgore.performance.p05TabWidths=true",
            Self::ChatText => "-Dgore.performance.p05ChatText=true",
            Self::AtlasPbo => "-Dgore.performance.p05AtlasPbo=true",
            Self::AtlasPboDelta => "-Dgore.performance.p05AtlasPboDelta=true",
            Self::FastCloudMesh => "-Dgore.performance.p05FastCloudMesh=true",
            Self::ExactFrustum => "-Dgore.performance.p04ExactFrustum=true",
            Self::TerrainSnapshotOpaque => "-Dgore.performance.terrainSnapshotOpaque=true",
            Self::TerrainMeshReuse => "-Dgore.performance.terrainMeshReuse=true",
            Self::ItemRuns => "-Dgore.performance.p04ItemRuns=true",
            Self::ArmorTextureIds => "-Dgore.performance.p04ArmorTextureIds=true",
            Self::MipMemo => "-Dgore.performance.p06MipMemo=true",
            Self::StatusIcons => "-Dgore.performance.p05StatusIcons=true",
            Self::AsciiWidths => "-Dgore.performance.p05AsciiWidths=true",
            Self::ExpandedParticles => "-Dgore.performance.p05ExpandedParticles=true",
            Self::TerrainMeshRangePatch => "-Dgore.performance.terrainMeshRangePatch=true",
            Self::PosePackets => "-Dgore.performance.p04PosePackets=true",
            Self::WeatherColumns => "-Dgore.performance.p05WeatherColumns=true",
            Self::GuiIconGeometry => "-Dgore.performance.p04GuiIconGeometry=true",
            Self::SignLayout => "-Dgore.performance.p04SignLayout=true",
            Self::WholeItemModel => "-Dgore.performance.p06WholeItemModel=true",
            Self::WeatherGeometry => "-Dgore.performance.p06WeatherGeometry=true",
            Self::BeaconShell => "-Dgore.performance.p06BeaconShell=true",
        }
    }

    fn requires_celeritas(self) -> bool {
        !matches!(
            self,
            Self::PackedParticles
                | Self::RelativeGlyphLayout
                | Self::PackedGlyphs
                | Self::ScoreOrder
                | Self::TextWidths
                | Self::CameraUnproject
                | Self::HudJournal
                | Self::BulkEntity
                | Self::RetainedGeometry
                | Self::EntityRecords
                | Self::StaticParts
                | Self::ItemQuads
                | Self::TabOrder
                | Self::TabWidths
                | Self::ChatText
                | Self::FastCloudMesh
                | Self::ExactFrustum
                | Self::ItemRuns
                | Self::ArmorTextureIds
                | Self::MipMemo
                | Self::StatusIcons
                | Self::AsciiWidths
                | Self::ExpandedParticles
                | Self::PosePackets
                | Self::WeatherColumns
                | Self::GuiIconGeometry
                | Self::SignLayout
                | Self::WholeItemModel
                | Self::WeatherGeometry
                | Self::BeaconShell
        )
    }
}

#[derive(Subcommand)]
enum Action {
    #[cfg(all(windows, feature = "gore-future-1710"))]
    #[command(name = "play-1710", hide = true)]
    Play1710(gore1710_entry::Request),
    /// Provision Java and verify or repair the 1.8.9 installation.
    Install(Options),
    /// Sign in to a Minecraft Java account and run the game.
    Play {
        #[command(flatten)]
        launch: Launch,
        #[arg(long, value_enum, default_value = "max-fps", hide = true)]
        profile: PlayProfile,
        #[arg(
            long,
            value_enum,
            env = "GORE_AUTH_PROVIDER",
            default_value = "legacy"
        )]
        auth_provider: auth::ProviderKind,
        #[arg(long, value_enum, env = "GORE_AUTH_UI", default_value = "auto")]
        auth_ui: auth::SignInUi,
        #[arg(long, help = "Sign in again with the selected provider")]
        reauthenticate: bool,
        /// Trust and run local custom-mods JARs for this one launch. They have access to your files and game session.
        #[arg(long)]
        trust_custom_mods: bool,
        /// Use exactly this saved Minecraft profile instead of the legacy session.
        #[arg(long)]
        account: Option<String>,
    },
    /// Add a Minecraft account using official Microsoft sign-in.
    AccountAdd,
    /// Launch the built-in single-player Minecraft demo.
    Demo(Launch),
    /// Capture a stationary demo-world run and emit a frame-time summary.
    Benchmark(Launch),
    /// Run a matched performance trial in an isolated local world.
    Trial {
        #[command(flatten)]
        launch: Launch,
        #[arg(long)]
        agent: PathBuf,
        #[arg(long)]
        instance: PathBuf,
        /// Use the saved Microsoft account and launch the full game.
        #[arg(long)]
        licensed: bool,
        /// Create a new seeded full-game fixture and exit.
        #[arg(long, requires = "licensed")]
        prepare_world: bool,
        /// Use this Pylon build and a Java 25 executable for this trial.
        #[arg(long, requires_all = ["java", "mod_jar", "fastutil_jar"])]
        pylon_jar: Option<PathBuf>,
        /// Override fastutil with the matching dependency for the renderer experiment.
        #[arg(long, requires = "pylon_jar")]
        fastutil_jar: Option<PathBuf>,
        /// Add another renderer build to this offline trial.
        #[arg(long, requires = "pylon_jar")]
        renderer_jar: Option<PathBuf>,
        /// Enable the Gore Client render optimizations in a licensed Pylon trial.
        #[arg(long, requires_all = ["pylon_jar", "licensed"])]
        performance_client: bool,
        /// Include the packaged add-on modules in this candidate run.
        #[arg(long, requires = "performance_client")]
        bundle_modules: bool,
    },
    /// Summarize one Gore Client frame capture as JSON.
    Frames { csv: PathBuf },
}

/// Native selection must never enter the conventional launch path, even with no experiments.
fn validate_backend(action: &Action) -> Result<()> {
    ensure!(
        !matches!(action, Action::Play { profile: PlayProfile::NativeVulkan, .. }),
        "NATIVE_START_REJECTED NATIVE_NOT_READY: VK08/2 production launch owner and complete native scene readiness are not integrated; no OpenGL fallback"
    );
    Ok(())
}

/// Validate experiment combinations before any runtime provisioning or sign-in.
fn validate_experiments(action: &Action) -> Result<()> {
    use TerrainExperiment::*;
    let launch = match action {
        Action::Play { launch, .. }
        | Action::Trial { launch, .. }
        | Action::Demo(launch)
        | Action::Benchmark(launch) => launch,
        _ => return Ok(()),
    };
    let selected = &launch.experiments;
    if selected.is_empty() {
        return Ok(());
    }
    if selected.contains(&ExactFrustum) {
        // The Java adapter also checks the actual loaded mod IDs and culler types.
        // Pylon is incompatible even when Celeritas is disabled.
        ensure!(
            matches!(
                action,
                Action::Trial {
                    licensed: true,
                    prepare_world: false,
                    performance_client: false,
                    bundle_modules: false,
                    pylon_jar: None,
                    fastutil_jar: None,
                    renderer_jar: None,
                    ..
                }
            ) && launch.options.mod_jar.is_some()
                && selected.len() == 1
                && launch.disable_optimization.is_empty()
                && !launch.compact_vertices
                && launch.frame_queue_limit.is_none()
                && !launch.experimental_lighting
                && !launch.windows_priority_boost,
            "exact-frustum requires a dedicated licensed vanilla/Gore trial with a client JAR, no Pylon, renderer, bundled modules or other experiments"
        );
        return Ok(());
    }
    ensure!(
        matches!(
            action,
            Action::Play {
                profile: PlayProfile::Experimental,
                ..
            } | Action::Trial {
                performance_client: true,
                ..
            }
        ),
        "--experiment requires the Experimental profile or a Performance-client trial"
    );
    let renderer_present = !launch
        .disable_optimization
        .contains(&Optimization::Celeritas)
        && matches!(
            action,
            Action::Play {
                profile: PlayProfile::Experimental,
                ..
            } | Action::Trial {
                renderer_jar: Some(_),
                ..
            }
        );
    ensure!(
        renderer_present
            || !selected
                .iter()
                .any(|experiment| experiment.requires_celeritas()),
        "the selected terrain or frame queue experiment requires an enabled Celeritas renderer"
    );
    ensure!(
        !selected.contains(&VerifyDirectTerrain) || selected.contains(&DirectTerrain),
        "verify-direct-terrain requires the direct-terrain experiment"
    );
    ensure!(
        !selected.contains(&TerrainQuadMetadata) || selected.contains(&DirectTerrain),
        "terrain-quad-metadata requires the direct-terrain experiment"
    );
    ensure!(
        !selected.contains(&TerrainSnapshotRetained)
            || (selected.contains(&TerrainSnapshot) && selected.contains(&TerrainSnapshotStone)),
        "terrain-snapshot-retained requires terrain-snapshot and terrain-snapshot-stone"
    );
    ensure!(
        !selected.contains(&TerrainSnapshotStone) || selected.contains(&TerrainSnapshot),
        "terrain-snapshot-stone requires terrain-snapshot"
    );
    ensure!(
        !selected.iter().any(|experiment| matches!(experiment, TerrainSnapshotOpaque | TerrainMeshReuse))
            || (selected.contains(&TerrainSnapshot) && selected.contains(&TerrainSnapshotStone)),
        "terrain-snapshot-opaque and terrain-mesh-reuse require terrain-snapshot and terrain-snapshot-stone"
    );
    ensure!(
        !selected.contains(&TerrainMeshRangePatch)
            || (selected.contains(&TerrainSnapshot) && selected.contains(&TerrainSnapshotStone)),
        "terrain-mesh-range-patch requires terrain-snapshot and terrain-snapshot-stone"
    );
    ensure!(
        !selected.contains(&AtlasPboDelta) || selected.contains(&AtlasPbo),
        "atlas-pbo-delta requires atlas-pbo"
    );
    ensure!(
        !launch
            .disable_optimization
            .contains(&Optimization::AtlasUploads)
            || !selected
                .iter()
                .any(|experiment| matches!(experiment, AtlasPbo | AtlasPboDelta)),
        "atlas PBO experiments require atlas uploads"
    );
    Ok(())
}

#[cfg(test)]
mod experiment_tests {
    use super::*;

    fn check(args: &[&str]) -> Result<()> {
        let cli = Cli::try_parse_from(std::iter::once("gore").chain(args.iter().copied()))?;
        validate_backend(&cli.action)?;
        validate_experiments(&cli.action)
    }

    #[test]
    fn native_profile_is_explicit_and_refuses_all_legacy_dispatch() {
        for extra in [vec![], vec!["--experiment", "direct-terrain"]] {
            let mut args = vec!["play", "--profile", "native-vulkan"];
            args.extend(extra);
            let err = check(&args).unwrap_err().to_string();
            assert!(err.contains("NATIVE_START_REJECTED NATIVE_NOT_READY"));
            assert!(err.contains("no OpenGL fallback"));
        }
        for profile in ["standard", "performance", "max-fps", "experimental"] {
            assert!(check(&["play", "--profile", profile]).is_ok());
        }
    }

    #[test]
    fn standard_is_a_separate_plain_profile() {
        assert!(PlayProfile::Standard.effective() == PlayProfile::Standard);
        assert!(PlayProfile::Performance.effective() == PlayProfile::MaxFps);
        assert!(PlayProfile::MaxFps.effective() == PlayProfile::MaxFps);
        // The renderer and its modules can never be requested through Standard.
        assert!(check(&["play", "--profile", "standard", "--experiment", "fast-cloud-mesh"]).is_err());
    }

    #[test]
    fn registered_experiments_are_opt_in_and_map_to_actual_properties() {
        let cli = Cli::try_parse_from(["gore", "play", "--profile", "experimental"]).unwrap();
        let Action::Play { launch, .. } = cli.action else {
            panic!("expected play")
        };
        assert!(launch.experiments.is_empty());
        for (name, property, renderer) in [
            ("beacon-shell", "-Dgore.performance.p06BeaconShell=true", false),
            (
                "terrain-snapshot-retained",
                "-Dgore.performance.terrainSnapshotRetained=true",
                true,
            ),
            (
                "fast-cloud-mesh",
                "-Dgore.performance.p05FastCloudMesh=true",
                false,
            ),
            (
                "exact-frustum",
                "-Dgore.performance.p04ExactFrustum=true",
                false,
            ),
        ] {
            let value = TerrainExperiment::from_str(name, false).unwrap();
            assert_eq!(value.property(), property);
            assert_eq!(value.requires_celeritas(), renderer);
        }
    }

    #[test]
    fn retained_snapshot_requires_both_parents_and_renderer() {
        for flags in [
            "terrain-snapshot-retained",
            "terrain-snapshot,terrain-snapshot-retained",
            "terrain-snapshot-stone,terrain-snapshot-retained",
        ] {
            let error =
                check(&["play", "--profile", "experimental", "--experiment", flags]).unwrap_err();
            assert!(error.to_string().contains(
                "terrain-snapshot-retained requires terrain-snapshot and terrain-snapshot-stone"
            ));
        }
        let all = "terrain-snapshot,terrain-snapshot-stone,terrain-snapshot-retained";
        assert!(check(&["play", "--profile", "experimental", "--experiment", all]).is_ok());
        assert!(
            check(&[
                "play",
                "--profile",
                "experimental",
                "--experiment",
                all,
                "--disable-optimization",
                "celeritas"
            ])
            .is_err()
        );
    }

    #[test]
    fn client_cloud_does_not_require_celeritas_but_remains_experimental() {
        assert!(
            check(&[
                "play",
                "--profile",
                "experimental",
                "--experiment",
                "fast-cloud-mesh",
                "--disable-optimization",
                "celeritas"
            ])
            .is_ok()
        );
        assert!(
            check(&[
                "play",
                "--profile",
                "performance",
                "--experiment",
                "fast-cloud-mesh"
            ])
            .is_err()
        );
    }

    #[test]
    fn negative_frustum_is_only_a_dedicated_licensed_vanilla_trial() {
        let base = [
            "trial",
            "--agent",
            "agent.jar",
            "--instance",
            "fixture",
            "--mod-jar",
            "client.jar",
        ];
        let mut valid = base.to_vec();
        valid.extend(["--licensed", "--experiment", "exact-frustum"]);
        assert!(check(&valid).is_ok());
        for extra in [
            vec!["--prepare-world"],
            vec!["--experiment", "fast-cloud-mesh"],
            vec![
                "--java",
                "java.exe",
                "--pylon-jar",
                "pylon.jar",
                "--fastutil-jar",
                "fastutil.jar",
            ],
            vec![
                "--java",
                "java.exe",
                "--pylon-jar",
                "pylon.jar",
                "--fastutil-jar",
                "fastutil.jar",
                "--performance-client",
                "--bundle-modules",
            ],
        ] {
            let mut args = valid.clone();
            args.extend(extra);
            assert!(check(&args).is_err());
        }
        let mut unlicensed = base.to_vec();
        unlicensed.extend(["--experiment", "exact-frustum"]);
        assert!(check(&unlicensed).is_err());
        assert!(
            check(&[
                "trial",
                "--agent",
                "agent.jar",
                "--instance",
                "fixture",
                "--licensed",
                "--experiment",
                "exact-frustum"
            ])
            .is_err()
        );
        assert!(
            check(&[
                "play",
                "--profile",
                "experimental",
                "--experiment",
                "exact-frustum"
            ])
            .is_err()
        );
    }
}

fn main() -> Result<()> {
    let started = Instant::now();
    let executable = env::current_exe()?;
    let bundle = executable.parent().context("locate launcher directory")?;
    let bundled_client = bundle.join("gore-client.jar");
    #[cfg(all(windows, feature = "gore-bootstrap-owner-release", feature = "gore-future-1710"))]
    if env::args_os().len()==2 && env::args_os().nth(1).as_deref()==Some(std::ffi::OsStr::new("--check-preview-runtime")) {
        let data=env::var_os("GORE_DATA_DIR").or_else(|| env::var_os("WIPED_DATA_DIR")).map(PathBuf::from).context("Missing preview root")?;
        ensure!(data.file_name()==Some(std::ffi::OsStr::new("GoreClient-Preview")), "Requires the local preview");
        let active=staging::verify_1710_play(&executable,&data)?;
        let java=vendor_java::acquire(&active.data)?;
        let pylon=vendor_pylon::acquire(&active.data)?;
        ensure!(java.java().is_file() && pylon.jar().is_file(), "Missing runtime files");
        for line in [user_mods::GameLine::Ornithe189,user_mods::GameLine::Ornithe1710] {
            user_mods::directory_for(&active.data,line)?;
        }
        user_mods::stage(&active.data,Some(user_mods::Choice::Clean),&mut Vec::new())?;
        println!("Verified signed app, Java, Pylon, clean launch snapshot and both mod folders.");
        if official_packs::BUILT_IN {
            let mut extras=Vec::new();
            let _packs=official_packs::stage_bundled(&active.data,bundle,&mut extras)?;
            ensure!(extras.len()==2,"Built-in Packs snapshot must have two pinned libraries");
            println!("Verified the built-in 1.8.9 Packs and OSL payload; no game launched.");
        } else if user_mods::directory(&active.data)?.join("mod-packs.jar").is_file() {
            let mut arguments=minecraft::fabric_jvm_arguments()?;
            let staged=user_mods::stage(&active.data,Some(user_mods::Choice::TrustedOnce),&mut arguments)?;
            ensure!(staged.as_ref().is_some_and(user_mods::StagedMods::includes_official_packs),"Packs was not staged");
            official_packs::ensure_osl(bundle,&mut Vec::new())?;
            println!("Verified 1.8.9 Mods snapshot, official Packs and bundled Ornithe libraries.");
        }
        return Ok(());
    }
    // Waits for the launcher to close, then opens GoreClient.exe again. See reopen.rs.
    #[cfg(windows)]
    if env::args_os().len() == 3 && env::args_os().nth(1).as_deref() == Some(std::ffi::OsStr::new(reopen::ARGUMENT)) {
        let id = env::args().nth(2).and_then(|n| n.parse().ok()).context("which updater")?;
        return reopen::wait_and_open(id);
    }
    // The private GUI entrypoint is supervised with owned pipes and cannot auto-update itself.
    #[cfg(windows)]
    if env::args_os().len() == 2 && env::args_os().nth(1).as_deref() == Some(std::ffi::OsStr::new(bootstrap_protocol::GUI_ARGUMENT)) {
        let opened = (|| -> Result<()> {
            let data = env::var_os("GORE_DATA_DIR").or_else(|| env::var_os("WIPED_DATA_DIR")).map(PathBuf::from).filter(|p| p.is_absolute())
                .context("the supervised Gore Client profile must be absolute")?;
            ensure!(bundled_client.is_file(), "Gore Client bundle is incomplete");
            // Installed updaters cannot replace themselves; refresh GoreClient.exe from here.
            release_cleanup::start(&executable, &data);
            // An older GoreClient.exe still names the earlier folder.
            let data = home::player_data(&home::user_folder()?, &user_mods::local_folder()?, &data);
            profile_upgrade::migrate(&data)?;
            game_files::prepare(&data);
            outer_update::start(&data);
            window::run(&executable, &data, &bundled_client, true)
        })();
        if let Err(error) = &opened { bootstrap_protocol::child_failed(error); }
        return opened;
    }
    // The try-out build opens on its own, beside the installed launcher. It starts no update,
    // changes no installed file and uses the player's normal profile.
    #[cfg(all(windows, feature = "gore-slide-preview"))]
    if env::args_os().len() == 1 {
        let data = env::var_os("GORE_DATA_DIR").map(PathBuf::from)
            .or_else(|| env::var_os("LOCALAPPDATA").map(|p| PathBuf::from(p).join("GoreClient-Friends")))
            .filter(|p| p.is_absolute()).context("the Gore Client profile must be absolute")?;
        ensure!(bundled_client.is_file(), "Gore Client bundle is incomplete");
        return window::run(&executable, &data, &bundled_client, false);
    }
    #[cfg(all(windows, feature = "gore-friends-managed"))]
    if env::args_os().len() == 1 {
        anyhow::bail!("Open GoreClient.exe to verify updates before opening Gore Client.");
    }
    let mut cli = if env::args_os().len() == 1 && bundled_client.is_file() {
        // A double-click should use the same credentials and saves as the shortcuts.
        let data = env::var_os("GORE_DATA_DIR").or_else(|| env::var_os("WIPED_DATA_DIR"))
            .map(PathBuf::from)
            .unwrap_or_else(|| {
                bundle
                    .ancestors()
                    .nth(3)
                    .filter(|path| {
                        path.join("launcher/Cargo.toml").is_file()
                            && path.join(".gore/launcher.lock").is_file()
                    })
                    .unwrap_or(bundle)
                    .join(".gore")
            });
        #[cfg(windows)]
        {
            if let Ok(Some(next)) = update::next_launcher(&data, env!("CARGO_PKG_VERSION")) {
                // The verified release has its own directory. Preserve the active data and saves.
                if std::process::Command::new(&next).env("GORE_DATA_DIR", &data).spawn().is_ok() {
                    return Ok(());
                }
            }
            return window::run(&executable, &data, &bundled_client, false);
        }
        #[cfg(not(windows))]
        Cli::parse_from([
            executable.as_os_str(),
            "--data-dir".as_ref(),
            data.as_os_str(),
            "play".as_ref(),
            "--mod-jar".as_ref(),
            bundled_client.as_os_str(),
        ])
    } else if env::args_os().len() == 1 {
        Cli::command().print_help()?;
        return Ok(());
    } else {
        Cli::parse()
    };
    #[cfg(all(windows, feature = "gore-future-1710"))]
    if let Action::Play1710(request) = &cli.action {
        game_files::at(&cli.data_dir);
        return gore1710_entry::dispatch(&executable, &cli.data_dir, request);
    }
    if let Action::Play { profile, .. } = &mut cli.action {
        *profile = profile.effective();
    }
    // Before startup options, auth, data directory creation, or provisioning.
    validate_backend(&cli.action)?;
    match &cli.action {
        Action::Trial { launch, .. } => {
            ensure!(
                launch.initial_heap_mib.unwrap_or(512) <= launch.memory_mib,
                "initial heap must not exceed maximum heap"
            );
        }
        Action::Play { launch, .. } | Action::Demo(launch) | Action::Benchmark(launch) => {
            ensure!(
                launch.gc_collector.is_none() && launch.initial_heap_mib.is_none(),
                "collector and initial heap overrides are restricted to controlled trials"
            );
        }
        _ => {}
    }
    if matches!(&cli.action, Action::Play { profile: PlayProfile::Standard, .. }) {
        profile_upgrade::migrate(&cli.data_dir)?;
    }
    if let Action::Play {
        launch,
        profile: PlayProfile::Performance | PlayProfile::MaxFps | PlayProfile::Experimental,
        ..
    } = &mut cli.action
    {
        profile_upgrade::migrate(&cli.data_dir)?;
        performance::apply_startup_options(&cli.data_dir, launch)?;
    }
    validate_experiments(&cli.action)?;
    if let Action::Frames { csv } = &cli.action {
        return summarize(csv);
    }
    if matches!(&cli.action, Action::AccountAdd) {
        return auth::add_account(&cli.data_dir)
            .map_err(|_| anyhow::anyhow!("Microsoft account sign-in could not be completed."));
    }
    let account = match &cli.action {
        Action::Play { account, .. } => account.clone(),
        _ => None,
    };
    let (online_auth, reauthenticate) = match &cli.action {
        Action::Play {
            auth_provider,
            auth_ui,
            reauthenticate,
            ..
        } => {
            let auth = auth::OnlineAuth::configure(*auth_provider, *auth_ui)?;
            ensure!(
                auth.is_some() || (!reauthenticate && account.is_none()),
                "mock mode uses an isolated local demo"
            );
            (auth, *reauthenticate)
        }
        Action::Trial { licensed: true, .. } => (
            auth::OnlineAuth::configure(auth::ProviderKind::Legacy, auth::SignInUi::default())?,
            false,
        ),
        _ => (None, false),
    };
    let (options, mode) = match &cli.action {
        Action::Install(options) => (options, minecraft::Mode::Play),
        Action::Play { launch, .. } if online_auth.is_some() => {
            (&launch.options, minecraft::Mode::Play)
        }
        Action::Play { launch, .. } => (&launch.options, minecraft::Mode::Demo),
        Action::Demo(launch) => (&launch.options, minecraft::Mode::Demo),
        Action::Benchmark(launch) => (&launch.options, minecraft::Mode::Benchmark),
        Action::Trial {
            launch, licensed, ..
        } => (
            &launch.options,
            if *licensed {
                minecraft::Mode::Play
            } else {
                minecraft::Mode::Demo
            },
        ),
        #[cfg(all(windows, feature = "gore-future-1710"))]
        Action::Play1710(_) => anyhow::bail!("version-specific Play was not routed"),
        Action::Frames { .. } | Action::AccountAdd => unreachable!(),
    };
    let performance_play = matches!(
        &cli.action,
        Action::Play {
            profile: PlayProfile::Performance | PlayProfile::MaxFps | PlayProfile::Experimental,
            ..
        }
    );
    let max_fps = matches!(
        &cli.action,
        Action::Play {
            profile: PlayProfile::MaxFps,
            ..
        }
    );
    if performance_play {
        ensure!(
            mode == minecraft::Mode::Play,
            "Performance requires a licensed Minecraft account"
        );
        ensure!(
            options.java.is_none(),
            "Gore uses its own Java 25 and does not accept --java here"
        );
    }
    let mod_jar = options
        .mod_jar
        .as_ref()
        .or_else(|| performance_play.then_some(&bundled_client))
        .map(dunce::canonicalize)
        .transpose()
        .context("locate Gore Client JAR")?;
    if let Some(path) = &mod_jar {
        ensure!(path.is_file(), "Gore Client JAR must be a file");
    }
    let legacy_play = matches!(&cli.action, Action::Play { auth_provider: auth::ProviderKind::Legacy, .. });
    // A damaged bundle must stop Play before provisioning or requesting a session.
    let verified_client = if matches!(&cli.action, Action::Play { .. }) {
        client_integrity::verify(options.mod_jar.as_deref(), mod_jar.as_deref(), &bundled_client)?
    } else {
        None
    };
    game_files::at(&cli.data_dir);
    let player_mods = user_mods::select(&cli.action, mode, mod_jar.as_deref(), &bundled_client)?;
    ensure!(player_mods != Some(user_mods::Choice::TrustedOnce) || !reauthenticate,
        "sign in separately before using --trust-custom-mods");
    ensure!(
        mode != minecraft::Mode::Benchmark || mod_jar.is_some(),
        "benchmark requires --mod-jar"
    );
    if let Action::Play { launch, .. } | Action::Demo(launch) | Action::Benchmark(launch) =
        &cli.action
    {
        ensure!(
            launch.capture_frames.is_none() || mod_jar.is_some(),
            "--capture-frames requires the Gore Client JAR"
        );
    }

    fs::create_dir_all(&cli.data_dir)?;
    let root = dunce::canonicalize(cli.data_dir)?;
    let lock = File::options()
        .read(true)
        .write(true)
        .create(true)
        .truncate(false)
        .open(root.join("launcher.lock"))?;
    lock.try_lock()
        .context("another Gore Client process is using this data directory")?;
    #[cfg(windows)]
    if matches!(cli.action, Action::Play { .. }) { housekeeping::start(&root); }
    let http = download::http()?;
    let mut extra_mods = Vec::new();
    let mut fastutil = None;
    let launch_options = match &cli.action {
        Action::Play { launch, .. }
        | Action::Trial { launch, .. }
        | Action::Demo(launch)
        | Action::Benchmark(launch) => Some(launch),
        _ => None,
    };
    let disabled = launch_options.map_or([].as_slice(), |launch| {
        launch.disable_optimization.as_slice()
    });
    let use_celeritas = !disabled.contains(&Optimization::Celeritas);
    let performance_features = performance_play
        || matches!(
            &cli.action,
            Action::Trial {
                performance_client: true,
                ..
            }
        );
    let use_pack = performance_play
        || matches!(
            &cli.action,
            Action::Trial {
                bundle_modules: true,
                ..
            }
        );
    ensure!(
        disabled.is_empty() || performance_features,
        "--disable-optimization requires the Performance profile or --performance-client"
    );
    let compact_vertices = launch_options.is_some_and(|launch| launch.compact_vertices);
    let windows_priority_boost = launch_options.is_some_and(|launch| launch.windows_priority_boost);
    let experimental_lighting = launch_options.is_some_and(|launch| launch.experimental_lighting);
    ensure!(
        !compact_vertices || (performance_features && use_celeritas),
        "--compact-vertices requires an enabled Celeritas renderer"
    );
    ensure!(
        !launch_options.is_some_and(|launch| launch.frame_queue_limit.is_some())
            || (performance_features && use_celeritas),
        "--frame-queue-limit requires an enabled Celeritas renderer"
    );
    ensure!(
        !windows_priority_boost || use_pack,
        "--windows-priority-boost requires the packaged Performance profile or modules"
    );
    ensure!(
        !experimental_lighting
            || matches!(
                &cli.action,
                Action::Trial {
                    licensed: true,
                    bundle_modules: true,
                    prepare_world: false,
                    ..
                }
            ),
        "experimental lighting is restricted to isolated licensed trials"
    );
    if experimental_lighting {
        ensure!(performance::BUNDLES_LIGHTING_EVALUATION, "This release does not include the experimental lighting module");
        if let Action::Trial { instance, .. } = &cli.action {
            lighting_fixture::verify(&root, instance)?;
        }
    }
    if let Action::Trial {
        pylon_jar: Some(pylon),
        fastutil_jar: Some(fastutil_path),
        renderer_jar,
        ..
    } = &cli.action
    {
        extra_mods.push(trial_jar(pylon, "Pylon")?);
        fastutil = Some(trial_jar(fastutil_path, "fastutil")?);
        if let Some(renderer) = renderer_jar.as_ref().filter(|_| use_celeritas) {
            extra_mods.push(trial_jar(renderer, "renderer candidate")?);
        }
    }
    let runtime_start = Instant::now();
    let custom_java = options.java.as_deref().map(runtime::custom).transpose()?;
    // A trial can bring its own Pylon and fastutil. Every other route uses the pinned ones.
    let own_pylon = fastutil.is_some();
    // This one experiment measures the stock renderer and cannot run beside Pylon.
    let stock_lwjgl = launch_options
        .is_some_and(|launch| launch.experiments.contains(&TerrainExperiment::ExactFrustum));
    // Player launches only accept the managed profile. Local tools keep their runtime in their own data folder.
    #[cfg(all(windows, feature = "gore-friends-vendor-jbr"))]
    let player_play = mode == minecraft::Mode::Play && matches!(&cli.action, Action::Play { .. });
    #[cfg(all(windows, feature = "gore-friends-vendor-pylon"))]
    vendor_pylon::deny_bundled(bundle)?;
    // These leases stay in main scope across process::run, including JVM module loading.
    #[cfg(all(windows, feature = "gore-friends-vendor-jbr"))]
    let vendor_java = if custom_java.is_none() {
        Some(if player_play { vendor_java::acquire(&root) } else { vendor_java::acquire_local(&root) }
            .context("Could not verify the official Temurin Java runtime")?)
    } else { None };
    #[cfg(all(windows, feature = "gore-friends-vendor-pylon"))]
    let vendor_pylon = if !own_pylon {
        Some(if player_play { vendor_pylon::acquire(&root) } else { vendor_pylon::acquire_local(&root) }
            .context("Could not verify the official Pylon runtime")?)
    } else { None };
    let java = if own_pylon {
        custom_java.context("Pylon trials require --java")?
    } else {
        #[cfg(all(windows, feature = "gore-friends-vendor-jbr"))]
        let selected = match (&custom_java, &vendor_java) {
            (Some(java), _) => java.clone(),
            (None, Some(lease)) => lease.java(),
            (None, None) => anyhow::bail!("verified vendor Java lease is missing"),
        };
        let files = performance::Bundle::open(
            bundle,
            performance_play && use_celeritas,
            #[cfg(all(windows, feature = "gore-friends-vendor-jbr"))]
            selected,
            #[cfg(all(windows, feature = "gore-friends-vendor-pylon"))]
            vendor_pylon.as_ref().context("verified vendor Pylon lease is missing")?,
        )
        .context("Could not verify the Gore runtime libraries")?;
        if !stock_lwjgl {
            fastutil = Some(files.fastutil);
            extra_mods = files.mods;
        }
        #[cfg(not(all(windows, feature = "gore-friends-vendor-jbr")))]
        let java = custom_java.unwrap_or(files.java);
        #[cfg(all(windows, feature = "gore-friends-vendor-jbr"))]
        let java = files.java;
        java
    };
    if use_pack {
        extra_mods.extend(performance::modules(
            bundle,
            disabled,
            experimental_lighting,
            windows_priority_boost,
        )?);
    }
    eprintln!(
        "event=runtime_ready elapsed_ms={}",
        runtime_start.elapsed().as_millis()
    );
    let mut install = minecraft::install(&http, &root, mod_jar.is_some(), mode)?;
    let pylon_runtime = fastutil.is_some();
    if let Some(fastutil) = fastutil {
        install.use_pylon(&root, fastutil)?;
    }
    eprintln!(
        "event=install_ready elapsed_ms={}",
        started.elapsed().as_millis()
    );

    let (trial_agent, prepare_world) = if let Action::Trial {
        agent,
        instance,
        launch,
        licensed,
        prepare_world,
        ..
    } = &cli.action
    {
        ensure!(
            launch.capture_frames.is_none(),
            "trial uses the same external recorder in both configurations"
        );
        let instance = dunce::canonicalize(instance).context("locate prepared trial directory")?;
        ensure!(
            instance.join("options.txt").is_file(),
            "trial directory needs pinned options"
        );
        let world = if *licensed {
            "Gore_Benchmark"
        } else {
            "Demo_World"
        };
        let save = instance.join("saves").join(world);
        if *prepare_world {
            ensure!(
                !save.exists(),
                "fixture creation requires a fresh save directory"
            );
        } else {
            ensure!(
                save.join("level.dat").is_file(),
                "trial directory needs the {world} save"
            );
        }
        ensure!(
            !instance.join("trial-events.csv").exists(),
            "trial directory has already been used"
        );
        install.instance = instance;
        (Some(trial_jar(agent, "benchmark agent")?), *prepare_world)
    } else {
        (None, false)
    };
    if let Action::Play { launch, .. }
    | Action::Demo(launch)
    | Action::Benchmark(launch)
    | Action::Trial { launch, .. } = cli.action
    {
        // Keep the fresh Fabric directory alive until the child has exited.
        // Reject incompatible player files before obtaining a game session.
        // The supervised 1.7.10 entry returns before this 1.8.9-only lane.
        // "Normal" still excludes arbitrary player mods; built-ins are managed bytes.
        let built_in_packs = official_packs::BUILT_IN && performance_play;
        let _mods_snapshot = if built_in_packs {
            user_mods::stage_with_bundled_packs(&root, player_mods, &mut install.extra_jvm_arguments)?
        } else {
            user_mods::stage(&root, player_mods, &mut install.extra_jvm_arguments)?
        };
        let _built_in_packs = if built_in_packs {
            let mut additions=extra_mods.clone();
            let lease=official_packs::stage_bundled(&root,bundle,&mut additions)?;
            match official_packs::prepare_launch(&root,&install.instance,&mut install.extra_jvm_arguments) {
                Ok(())=>{extra_mods=additions;Some(lease)}
                Err(_)=> {
                    // Never migrate legacy credentials or let an unsafe/corrupt optional
                    // profile block ordinary Minecraft. Do not log private profile details.
                    eprintln!("event=builtin_packs_unavailable reason=profile");
                    install.extra_jvm_arguments.push("-Dgore.packs.profileUnavailable=true".into());
                    None
                }
            }
        } else {
            if _mods_snapshot.as_ref().is_some_and(user_mods::StagedMods::includes_official_packs) {
                official_packs::ensure_osl(bundle, &mut extra_mods)?;
                official_packs::prepare_launch(&root, &install.instance, &mut install.extra_jvm_arguments)?;
            }
            None
        };
        if use_pack
            && !launch
                .disable_optimization
                .contains(&Optimization::DynamicFps)
        {
            performance::seed_dynamic_fps(&install.instance)?;
        }
        let session = if player_mods == Some(user_mods::Choice::TrustedOnce) {
            // A modded Play never opens Microsoft sign-in or refreshes credentials.
            // Do not try another account or fall back to the clean Play auth flow.
            let cached = account.as_deref().context("choose a saved Minecraft account first")
                .and_then(|id| online_auth.as_ref().context("cached Minecraft account is unavailable")?
                    .cached_game_for_mods(&root, id));
            match cached {
                Ok(game) => game,
                Err(_) => {
                    eprintln!("event=custom_mods_saved_session_needed");
                    anyhow::bail!("Custom mods need an unexpired session for the selected account. Use Accounts or clean Launch to sign in first.");
                }
            }
        } else {
            match online_auth {
                Some(auth) => {
                    if account.is_some() {
                        auth.session_for_account(&root, reauthenticate, account.as_deref())?
                    } else {
                        auth.session(&root, reauthenticate)?
                    }
                },
                None => auth::Session::demo(),
            }
        };
        let natives = install.stage_natives(&root)?;
        #[cfg(all(windows, feature = "gore-future-1710"))]
        if player_mods.is_some() && verified_client.is_some() {
            shared_options::before_play(&root, &install.instance, shared_options::Edition::Modern);
            privacy::before_play(&root, &install.instance);
        }
        // Play of our own client file, with or without the player's mods.
        let bundled_play = legacy_play && verified_client.is_some();
        // Our own client with our own renderer. Anything else keeps the graphics it was made for.
        if bundled_play && pylon_runtime && performance_features && use_celeritas && trial_agent.is_none() {
            let engine = natives.path().join(performance::VULKAN_NAME);
            fs::write(&engine, game_files::VULKAN.read()?)?;
            extra_mods.push(engine);
            install.extra_jvm_arguments.extend(
                performance::vulkan_arguments(&install.instance.join("gore-performance.properties")).iter().map(|s| (*s).into()));
        }
        let game = process::run(
            &java,
            &install,
            natives.path(),
            &session,
            mod_jar.as_deref(),
            &launch,
            process::RunProfile {
                account_root: (player_mods == Some(user_mods::Choice::Clean) && bundled_play).then_some(root.as_path()),
                shared_cosmetics: player_mods.is_some() && bundled_play,
                mode,
                trial_agent: trial_agent.as_deref(),
                extra_mods: &extra_mods,
                pylon_runtime,
                prepare_world,
                performance_features,
                max_fps,
            },
        );
        game.context("Gore Client game launch failed on Java 25")?;
    }
    #[cfg(all(windows, feature = "gore-friends-vendor-pylon"))]
    drop(vendor_pylon);
    #[cfg(all(windows, feature = "gore-friends-vendor-jbr"))]
    drop(vendor_java);
    Ok(())
}

fn trial_jar(path: &Path, label: &str) -> Result<PathBuf> {
    let path = dunce::canonicalize(path).with_context(|| format!("locate {label} JAR"))?;
    ensure!(path.is_file(), "{label} JAR must be a file");
    Ok(path)
}

fn summarize(csv: &Path) -> Result<()> {
    let mut lines = BufReader::new(File::open(csv)?).lines();
    ensure!(
        lines.next().transpose()?.as_deref() == Some("frame,frame_ns"),
        "invalid frame CSV header"
    );
    let mut durations = Vec::new();
    for (frame, line) in lines.enumerate() {
        let line = line?;
        let (index, nanos) = line.split_once(',').context("invalid frame CSV row")?;
        let nanos: u64 = nanos.parse()?;
        ensure!(
            index.parse::<usize>()? == frame && nanos > 0,
            "invalid sample at frame {frame}"
        );
        durations.push(nanos as f64);
    }
    let count = durations.len();
    ensure!(count >= 1000, "at least 1000 samples are required");
    durations.sort_unstable_by(f64::total_cmp);
    let mean = |values: &[f64]| values.iter().sum::<f64>() / values.len() as f64;
    let percentile = |n: usize, d: usize| durations[(count * n).div_ceil(d) - 1];
    let low = |d: usize| 1e9 / mean(&durations[count - count.div_ceil(d)..]);
    let median = (durations[(count - 1) / 2] + durations[count / 2]) * 0.5;
    let average = mean(&durations);
    println!(
        "{}",
        serde_json::to_string_pretty(&json!({
            "frames": count,
            "average_fps": 1e9 / average,
            "median_fps": 1e9 / median,
            "low_1_percent_fps": low(100),
            "low_0_1_percent_fps": low(1000),
            "p50_frame_ms": median / 1e6,
            "p95_frame_ms": percentile(95, 100) / 1e6,
            "p99_frame_ms": percentile(99, 100) / 1e6,
            "p99_9_frame_ms": percentile(999, 1000) / 1e6,
            "frame_ms_stddev": (durations.iter().map(|duration| (duration - average).powi(2)).sum::<f64>()
                / count as f64).sqrt() / 1e6
        }))?
    );
    Ok(())
}

