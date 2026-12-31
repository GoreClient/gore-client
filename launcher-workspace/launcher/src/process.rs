use crate::{
    Launch, Optimization, TrialCollector,
    auth::Session,
    minecraft::{Installation, Mode, VERSION},
};
use anyhow::{Context, Result, bail, ensure};
use std::{
    env,
    ffi::OsString,
    fs::{self, File},
    io::{BufRead, BufReader, BufWriter, Read, Write},
    path::Path,
    process::{Command, Stdio},
    sync::Mutex,
    thread,
    time::Instant,
};

#[cfg(windows)]
#[path = "ridge_launch_flags.rs"]
mod ridge_launch_flags;

/// `account_root` is only present for a clean, signed-in Play of the bundled client. Normal mode
/// always carries Gore's own verified modules, so their presence says nothing about player mods.
fn public_cosmetics(signed_in_play: bool, trial: bool) -> bool {
    cfg!(feature = "gore-public-cosmetics-rollout") && signed_in_play && !trial
}
#[cfg(test)]
#[test]
fn normal_play_uses_public_cosmetics() {
    assert_eq!(public_cosmetics(true, false), cfg!(feature = "gore-public-cosmetics-rollout"));
    assert!(!public_cosmetics(false, false) && !public_cosmetics(true, true));
}

pub struct RunProfile<'a> {
    pub account_root: Option<&'a Path>,
    /// Also with the player's own mods: up to 0.1.20 "With mods" silently had no shared cosmetics.
    pub shared_cosmetics: bool,
    pub mode: Mode,
    pub trial_agent: Option<&'a Path>,
    pub extra_mods: &'a [std::path::PathBuf],
    pub pylon_runtime: bool,
    pub prepare_world: bool,
    pub performance_features: bool,
    pub max_fps: bool,
}

pub fn run(
    java: &Path,
    install: &Installation,
    natives: &Path,
    session: &Session,
    mod_jar: Option<&Path>,
    options: &Launch,
    profile: RunProfile<'_>,
) -> Result<()> {
    let RunProfile {
        account_root,
        shared_cosmetics,
        mode,
        trial_agent,
        extra_mods,
        pylon_runtime,
        prepare_world,
        performance_features,
        max_fps,
    } = profile;
    let logs = install.instance.join("launcher-logs");
    fs::create_dir_all(&logs)?;
    let (file, log_path) = tempfile::Builder::new()
        .prefix("game-")
        .suffix(".log")
        .tempfile_in(logs)?
        .keep()?;
    let log = Mutex::new(BufWriter::new(file));
    let logging = natives.join("logging.xml");
    fs::write(&logging, include_bytes!("../logging.xml"))?;
    let mut command = Command::new(java);
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        command.creation_flags(0x0800_0000); // CREATE_NO_WINDOW: the game has its own window
    }
    command.arg(concat!("-Dgore.release=", env!("CARGO_PKG_VERSION"))); // shown on the main menu
    if account_root.is_some() { command.arg("-Dgore.liveAccounts=true"); }
    command
        .current_dir(&install.instance)
        .arg(format!("-Xmx{}m", options.memory_mib))
        .arg(property("-Djava.library.path=", natives));
    #[cfg(windows)]
    if mod_jar.is_some() {
        command.arg("-Dgore.cosmetics.apiReady=true");
        if public_cosmetics(shared_cosmetics, trial_agent.is_some())
        { command.arg("-Dgore.cosmetics.public=true"); }
        apply_gore_graphics(&mut command, mode, trial_agent.is_some());
        if let Some(separate) = crate::window::separate_packs(&install.instance) {
            command.arg(format!("-Dgore.separatePacks={separate}"));
        }
    }
    command.args(&install.extra_jvm_arguments);
    if !pylon_runtime {
        command.args(Installation::stock_lwjgl_arguments(natives));
    }
    command.arg(property("-Dlog4j.configurationFile=", &logging));
    if performance_features {
        // For non-trial Play, this main-path Performance profile uses the
        // verified bundled renderer unless Celeritas is explicitly disabled.
        #[cfg(windows)]
        let ridge_seed = (mode == Mode::Play && trial_agent.is_none() && pylon_runtime
            && !options.disable_optimization.contains(&Optimization::Celeritas))
            .then(|| ridge_launch_flags::load(&install.instance));
        for (optimization, key) in [
            (Optimization::HudBatching, "hudBatching"),
            (Optimization::NametagBatching, "nametagBatching"),
            (Optimization::ModelBatching, "modelBatching"),
            (Optimization::EntityBatching, "entityBatching"),
            (Optimization::GlState, "glState"),
            (Optimization::TerrainUploads, "uploadBudget"),
            (Optimization::ModelScratch, "modelScratch"),
            (Optimization::BlockEntityCulling, "blockEntityCulling"),
            (Optimization::AtlasUploads, "atlasUploads"),
        ] {
            let disabled = options.disable_optimization.contains(&optimization);
            #[cfg(windows)]
            if ridge_seed.is_some_and(|seed| seed.append(&mut command, &optimization, disabled)) {
                continue;
            }
            let key = if disabled {
                format!("{key}.forceOff")
            } else {
                key.to_owned()
            };
            command.arg(format!("-Dgore.performance.{key}=true"));
        }
    }
    if max_fps {
        command.arg("-Dgore.performance.maxFps=true");
        command.arg("-Dgore.performance.entityOcclusion=true");
        command.arg("-Dgore.performance.preset=max-fps");
    } else if performance_features {
        command.arg("-Dgore.performance.preset=performance");
    }
    if options.compact_vertices {
        command.arg("-Dgore.performance.compactVertices=true");
    }
    if let Some(limit) = options.frame_queue_limit {
        command.arg(format!("-Dgore.performance.frameQueueLimit={limit}"));
    }
    command.args(
        options
            .experiments
            .iter()
            .map(|experiment| experiment.property()),
    );
    if let Some(agent) = trial_agent {
        command.arg("-Dgore.performance.isolated=true");
        command.env(
            "GORE_TRIAL_LICENSED",
            if mode == Mode::Play { "1" } else { "0" },
        );
        command.env(
            "GORE_TRIAL_PREPARE_WORLD",
            if prepare_world { "1" } else { "0" },
        );
        let initial_heap = options.initial_heap_mib.unwrap_or(512);
        ensure!(initial_heap <= options.memory_mib, "initial heap must not exceed maximum heap");
        command.arg(property("-javaagent:", agent))
            .arg(format!("-Xms{initial_heap}m"));
        match options.gc_collector.unwrap_or(TrialCollector::Parallel) {
            TrialCollector::Default => {},
            TrialCollector::Parallel => { command.arg("-XX:+UseParallelGC"); },
            TrialCollector::G1 => { command.arg("-XX:+UseG1GC"); },
            TrialCollector::Zgc => {
                command.arg("-XX:+UseZGC");
            },
        }
        command.arg("-Xlog:gc*:file=gc.log:time,uptime,level,tags");
    }
    if options.diagnostics {
        let stem = log_path
            .file_stem()
            .and_then(|s| s.to_str())
            .context("game log name is unavailable")?;
        let gc = format!("launcher-logs/{stem}-gc.log");
        command.arg(format!(
            "-Dgore.diagnostics.path=launcher-logs/{stem}-memory.csv"
        ));
        if options.phase_diagnostics {
            command.arg("-Dgore.diagnostics.phases=true");
        }
        // Generic JFR profiles can record Java arguments and system
        // properties, which include Minecraft session credentials.
        let events = format!("launcher-logs/{stem}.jfc");
        fs::write(
            install.instance.join(&events),
            include_bytes!("diagnostics.jfc"),
        )?;
        command
            .arg(format!("-Xlog:gc*:file={gc}:time,uptime,level,tags"))
            .arg(format!(
                "-XX:StartFlightRecording=settings={events},filename=launcher-logs/{stem}.jfr,dumponexit=true,maxsize=96m"
            ));
    }
    if let Some(mods) = stage_mods(natives, mod_jar, extra_mods)? {
        command.arg(mods);
    }
    let frame_count = options
        .capture_frames
        .or((mode == Mode::Benchmark).then_some(3000));
    let capture_path = frame_count.map(|_| log_path.with_extension("csv"));
    if let (Some(frames), Some(filename)) = (frame_count, &capture_path) {
        eprintln!("event=capture_armed file={}", filename.display());
        command
            .arg(format!("-Dgore.frames={frames}"))
            .arg(property("-Dgore.frames.path=", filename));
    }
    if mode == Mode::Benchmark {
        command.arg("-Dgore.benchmark.demo=true");
    }
    let classpath = if let Some(agent) = trial_agent {
        // Knot checks that parent-loaded classes came from the launch classpath.
        // On modern Java, -javaagent alone does not expose the agent to the game.
        env::join_paths(env::split_paths(&install.classpath).chain(std::iter::once(agent.into())))?
    } else {
        install.classpath.clone()
    };
    command.arg("-cp").arg(classpath).arg(&install.main_class);
    for arg in install.game_arguments.split_ascii_whitespace() {
        let value = match arg {
            "${auth_player_name}" => session.name.as_ref(),
            "${version_name}" => VERSION.as_ref(),
            "${game_directory}" => install.instance.as_os_str(),
            "${assets_root}" => install.assets.as_os_str(),
            "${assets_index_name}" => install.asset_index.as_ref(),
            "${auth_uuid}" => session.id.as_ref(),
            "${auth_access_token}" => session.access_token.as_ref(),
            "${user_properties}" => "{}".as_ref(),
            "${user_type}" => session.kind.as_ref(),
            _ if arg.starts_with("--") => arg.as_ref(),
            _ => bail!("unsupported Mojang launch argument"),
        };
        command.arg(value);
    }
    if mode != Mode::Play {
        command.arg("--demo");
    }
    command.args(crate::quick_join::connect(options.join.as_deref())?);
    let started = Instant::now();
    let mut game = command
        .stdin(if account_root.is_some() { Stdio::piped() } else { Stdio::null() })
        .stdout(Stdio::piped())
        .stderr(Stdio::piped())
        .spawn()
        .context("start Minecraft JVM")?;
    eprintln!(
        "event=game_spawned pid={} log={}",
        game.id(),
        log_path.display()
    );
    let stdout = game.stdout.take().context("game stdout is unavailable")?;
    let stderr = game.stderr.take().context("game stderr is unavailable")?;
    let status = supervise(&mut game, stdout, stderr, &log, session, account_root)?;
    eprintln!(
        "event=game_exited elapsed_ms={} status={status}",
        started.elapsed().as_millis()
    );
    ensure!(
        status.success(),
        "Minecraft exited with {status}. See {}",
        log_path.display()
    );
    if mode == Mode::Benchmark {
        let capture_path = capture_path.context("benchmark frame capture was not configured")?;
        ensure!(
            capture_path.is_file(),
            "benchmark ended before recording frames. See {}",
            log_path.display()
        );
        crate::summarize(&capture_path)?;
    }
    Ok(())
}

/// Copy the client and runtime mods beside the natives and name exactly those files for the loader.
fn stage_mods(natives: &Path, client: Option<&Path>, extra: &[std::path::PathBuf]) -> Result<Option<OsString>> {
    let mut mods = Vec::new();
    if let Some(jar) = client {
        let staged = natives.join("gore-client.jar");
        fs::copy(jar, &staged).with_context(|| format!("stage {}", jar.display()))?;
        mods.push(staged);
    }
    for (index, source) in extra.iter().enumerate() {
        let destination = natives.join(format!("runtime-mod-{index}.jar"));
        fs::copy(source, &destination).with_context(|| format!("stage {}", source.display()))?;
        mods.push(destination);
    }
    if mods.is_empty() {
        return Ok(None);
    }
    let mut arg = OsString::from("-Dfabric.addMods=");
    arg.push(env::join_paths(mods)?);
    Ok(Some(arg))
}

#[test]
fn plain_routes_load_pylon_with_or_without_the_client() -> Result<()> {
    let dir = tempfile::tempdir()?;
    let (client, pylon) = (dir.path().join("client.jar"), dir.path().join("pylon.jar"));
    fs::write(&client, b"client")?;
    fs::write(&pylon, b"pylon")?;
    let natives = dir.path().join("natives");
    fs::create_dir(&natives)?;
    let paths = |arg: OsString| -> Vec<_> {
        env::split_paths(arg.to_str().unwrap().strip_prefix("-Dfabric.addMods=").unwrap()).collect()
    };
    let vanilla = paths(stage_mods(&natives, None, std::slice::from_ref(&pylon))?.unwrap());
    assert_eq!(vanilla, [natives.join("runtime-mod-0.jar")]);
    assert_eq!(fs::read(&vanilla[0])?, b"pylon");
    let standard = paths(stage_mods(&natives, Some(&client), std::slice::from_ref(&pylon))?.unwrap());
    assert_eq!(standard, [natives.join("gore-client.jar"), natives.join("runtime-mod-0.jar")]);
    assert!(stage_mods(&natives, None, &[])?.is_none());
    Ok(())
}

fn property(prefix: &str, value: &Path) -> OsString {
    let mut arg = OsString::from(prefix);
    arg.push(value);
    arg
}

fn supervise(
    game: &mut std::process::Child,
    stdout: std::process::ChildStdout,
    stderr: std::process::ChildStderr,
    log: &Mutex<BufWriter<File>>,
    session: &Session,
    root: Option<&Path>,
) -> Result<std::process::ExitStatus> {
    let secrets = Mutex::new(vec![zeroize::Zeroizing::new(session.access_token.clone())]);
    let redactions = &secrets;
    thread::scope(|scope| {
        let bridge = root.zip(game.stdin.take()).map(|(dir, input)|
            crate::auth::live::Channel::open(scope, dir, input, redactions));
        let out = scope.spawn(move || stream(stdout, log, "stdout", redactions, bridge));
        let err = scope.spawn(move || stream(stderr, log, "stderr", redactions, None));
        let status = game.wait();
        out.join().map_err(|_| anyhow::anyhow!("stdout reader panicked"))??;
        err.join().map_err(|_| anyhow::anyhow!("stderr reader panicked"))??;
        Ok(status?)
    })
}

fn stream(
    reader: impl Read,
    log: &Mutex<BufWriter<File>>,
    pipe: &str,
    secrets: &Mutex<Vec<zeroize::Zeroizing<String>>>,
    bridge: Option<crate::auth::live::Channel>,
) -> Result<()> {
    let mut write_error = None;
    for line in BufReader::new(reader).split(b'\n') {
        let line = line?;
        if write_error.is_some() {
            continue;
        }
        let line = String::from_utf8_lossy(&line);
        if bridge.as_ref().is_some_and(|channel| channel.receive(&line)) { continue; }
        let mut redacted = line.into_owned();
        for secret in secrets.lock().expect("session redaction lock").iter() {
            if secret.len() > 1 && redacted.contains(secret.as_str()) {
                redacted = redacted.replace(secret.as_str(), "[redacted]");
            }
        }
        // Keep draining the pipe even if the log volume fills up.
        let mut log = log
            .lock()
            .map_err(|_| anyhow::anyhow!("game log lock poisoned"))?;
        if let Err(error) =
            writeln!(log, "[{pipe}] {}", redacted.trim_end_matches('\r')).and_then(|()| log.flush())
        {
            write_error = Some(error);
        }
    }
    if let Some(error) = write_error {
        return Err(error).context("write the game log");
    }
    Ok(())
}

#[cfg(all(windows, feature = "gore-future-1710"))]
fn shared_f2_roaming<'a>(home: Option<&Path>, roaming: Option<&'a Path>) -> Option<&'a Path> {
    use std::path::{Component, Prefix};
    let (home, roaming) = (home?, roaming?);
    if !home.is_absolute() || home.parent().is_none()
        || !matches!(home.components().next(), Some(Component::Prefix(p)) if matches!(p.kind(), Prefix::Disk(_)))
        || home.components().any(|c| matches!(c, Component::ParentDir | Component::CurDir))
        || roaming != home.join("AppData").join("Roaming")
    {
        return None;
    }
    Some(roaming)
}

#[cfg(all(test, windows, feature = "gore-future-1710"))]
#[test]
fn legacy_shared_f2_roaming_preserves_isolation() {
    let home = Path::new(r"C:\Users\Fixture");
    let roaming = Path::new(r"C:\Users\Fixture\AppData\Roaming");
    assert_eq!(shared_f2_roaming(Some(home), Some(roaming)), Some(roaming));
    assert!(shared_f2_roaming(None, Some(roaming)).is_none());
    assert!(shared_f2_roaming(Some(home), None).is_none());
    assert!(shared_f2_roaming(Some(home), Some(Path::new(r"C:\Gore\home\AppData\Roaming"))).is_none());
    assert!(shared_f2_roaming(Some(Path::new(r"\\share\Fixture")), Some(Path::new(r"\\share\Fixture\AppData\Roaming"))).is_none());
    assert!(shared_f2_roaming(Some(Path::new(r"C:\")), Some(Path::new(r"C:\AppData\Roaming"))).is_none());
    assert!(shared_f2_roaming(Some(Path::new(r"C:\Users\Fixture\..")), Some(Path::new(r"C:\Users\Fixture\..\AppData\Roaming"))).is_none());
}

// Dedicated 1.7.10 process plan: no default VERSION, Pylon, mod path overrides,
// benchmark agent, custom Java settings, diagnostics, demo, or updater.
#[cfg(all(windows, feature = "gore-future-1710"))]
pub(crate) fn run_1710(
    java: &Path,
    install: &crate::minecraft::gore1710::Managed1710,
    session: &Session,
    velox: bool,
    memory_mib: u16,
    account_root: Option<&Path>,
    join: Option<&str>,
) -> Result<()> {
    use crate::minecraft::gore1710::VERSION_1710;
    use std::os::windows::process::CommandExt;
    ensure!(!session.access_token.is_empty(), "licensed Play needs a valid Minecraft session");
    let (file, log_path) = tempfile::Builder::new().prefix("game-1710-").suffix(".log")
        .tempfile_in(&install.logs)?.keep()?;
    let log = Mutex::new(BufWriter::new(file));

    let mut command = Command::new(java);
    command.current_dir(&install.game).creation_flags(0x0800_0000) // CREATE_NO_WINDOW for console only
        .arg(format!("-Xmx{memory_mib}m")).args(&install.jvm)
        .env("USERPROFILE", &install.home).env("HOME", &install.home)
        .env("APPDATA", &install.appdata).env("LOCALAPPDATA", &install.localappdata)
        .env("TMP", &install.tmp).env("TEMP", &install.tmp)
        .env_remove("JAVA_TOOL_OPTIONS").env_remove("_JAVA_OPTIONS").env_remove("JDK_JAVA_OPTIONS")
        .env_remove("CLASSPATH").env_remove("GORE_SEPARATE_PACKS").env_remove("GORE_DATA_DIR");
    // Do not change the isolated child home. Only F2 and the list of other clients' packs get a checked host Roaming path.
    let host = env::var_os("USERPROFILE");
    let roaming = env::var_os("APPDATA");
    let f2 = shared_f2_roaming(host.as_deref().map(Path::new), roaming.as_deref().map(Path::new));
    command.env("GORE_F2_HOST_ROAMING", f2.unwrap_or_else(|| Path::new("")));
    command.arg(concat!("-Dgore.release=", env!("CARGO_PKG_VERSION"))); // shown on the main menu
    if account_root.is_some() { command.arg("-Dgore.liveAccounts=true"); }
    command.env("GORE_PREVIEW_DATA", env::var_os("LOCALAPPDATA").unwrap_or_default());
    command.arg("-Dgore.cosmetics1710.apiReady=true");
    if public_cosmetics(true, false) // a session was required above; with or without the player's mods
    { command.arg("-Dgore.cosmetics.public=true"); }
    if velox { command.args(crate::performance::vulkan_arguments(&install.game.join("config/gore-1710/performance.properties"))); }
    command.arg("-cp").arg(&install.classpath).arg(&install.main_class)
        .stdin(if account_root.is_some() { Stdio::piped() } else { Stdio::null() }).stdout(Stdio::piped()).stderr(Stdio::piped());
    for arg in &install.game_arguments {
        let value: &std::ffi::OsStr = match arg.as_str() {
            "${auth_player_name}" => session.name.as_ref(),
            "${version_name}" | "${assets_index_name}" => VERSION_1710.as_ref(),
            "${game_directory}" => install.game.as_os_str(),
            "${assets_root}" => install.assets.as_os_str(),
            "${auth_uuid}" => session.id.as_ref(),
            "${auth_access_token}" => session.access_token.as_ref(),
            "${user_properties}" => "{}".as_ref(),
            "${user_type}" => session.kind.as_ref(),
            flag if flag.starts_with("--") => flag.as_ref(),
            _ => bail!("unsupported 1.7.10 launch field"),
        };
        command.arg(value);
    }
    command.args(crate::quick_join::connect(join)?);
    // Never echo the command arguments: Minecraft's session material is in them.
    let started = Instant::now();
    let mut game = command.spawn().context("start verified Minecraft 1.7.10")?;
    eprintln!("event=game_spawned pid={} log={}", game.id(), log_path.display());
    let stdout = game.stdout.take().context("game stdout is unavailable")?;
    let stderr = game.stderr.take().context("game stderr is unavailable")?;
    let status = supervise(&mut game, stdout, stderr, &log, session, account_root)?;
    eprintln!("event=game_exited elapsed_ms={} status={status}", started.elapsed().as_millis());
    ensure!(status.success(), "Minecraft 1.7.10 exited with {status}. See {}", log_path.display());
    Ok(())
}

#[cfg(any(windows, test))]
fn apply_gore_graphics(command: &mut Command, mode: Mode, trial: bool) {
    if mode == Mode::Play && !trial {
        // The game reads these choices with Java Properties before its renderer starts.
        // Do not set test flags or pass any file contents as JVM args.
        command.arg("-Dgore.graphics.managedPlay=true");
    }
}

#[test]
fn gore_graphics_managed_play_only() {
    for mode in [Mode::Play, Mode::Demo, Mode::Benchmark] {
        for trial in [false, true] {
            let mut cmd = Command::new("java");
            apply_gore_graphics(&mut cmd, mode, trial);
            if mode == Mode::Play && !trial {
                assert_eq!(cmd.get_args().collect::<Vec<_>>(), ["-Dgore.graphics.managedPlay=true"]);
            } else {
                assert_eq!(cmd.get_args().count(), 0);
            }
        }
    }
}
