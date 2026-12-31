use anyhow::{Context, Result, ensure};
use std::{
    path::{Path, PathBuf},
    process::Command,
};

/// A Java supplied with --java. Every 1.8.9 route runs on Java 25.
pub fn custom(java: &Path) -> Result<PathBuf> {
    let java = dunce::canonicalize(java).context("locate the supplied Java executable")?;
    let mut command = Command::new(&java);
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        command.creation_flags(0x0800_0000); // CREATE_NO_WINDOW
    }
    let output = command
        .arg("-version")
        .output()
        .with_context(|| format!("run {}", java.display()))?;
    ensure!(
        output.status.success(),
        "could not query Java version at {}",
        java.display()
    );
    ensure!(
        major(&String::from_utf8_lossy(&output.stderr)) == Some(25),
        "Gore needs Java 25, but {} is a different version",
        java.display()
    );
    Ok(java)
}

fn major(version: &str) -> Option<u32> {
    version.split('"').nth(1)?.split(['.', '-', '+']).next()?.parse().ok()
}

#[test]
fn only_java_25_is_accepted() {
    for good in ["openjdk version \"25.0.5.1\" 2026-11-10 LTS", "openjdk version \"25\"", "openjdk version \"25-ea\""] {
        assert_eq!(major(good), Some(25));
    }
    for other in ["java version \"1.8.0_512\"", "openjdk version \"21.0.9\"", "openjdk version \"250.1\"", "25.0.5", ""] {
        assert_ne!(major(other), Some(25));
    }
}
