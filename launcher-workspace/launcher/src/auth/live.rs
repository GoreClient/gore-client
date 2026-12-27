//! One account worker per clean game, under Play's existing launcher.lock.
//! The child gets only profile summaries and Minecraft sessions over its inherited stdin.
use super::{accounts, auth_client, list_accounts, OnlineAuth, ProviderKind, Session, SignInRequired, SignInUi};
use anyhow::{Context, Result, ensure};
use std::{
    io::Write,
    path::Path,
    process::ChildStdin,
    sync::{Mutex, mpsc::{SyncSender, sync_channel}},
    thread,
};
use zeroize::Zeroizing;

pub(crate) struct Channel {
    prefix: String,
    requests: SyncSender<String>,
}

impl Channel {
    pub(crate) fn open<'a>(
        scope: &'a thread::Scope<'a, '_>,
        root: &'a Path,
        mut input: ChildStdin,
        secrets: &'a Mutex<Vec<Zeroizing<String>>>,
    ) -> Self {
        let nonce = uuid::Uuid::new_v4().simple().to_string();
        let prefix = format!("GORE-PLAY-{nonce} ");
        let (requests, jobs) = sync_channel::<String>(1);
        scope.spawn(move || -> std::io::Result<()> {
            writeln!(input, "{nonce}")?;
            for job in jobs {
                // A failure in one request must not take the account channel, or the launcher, with it.
                let done = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| dispatch(root, &job, secrets, &mut input)))
                    .unwrap_or_else(|_| Err(anyhow::anyhow!("account request stopped")));
                match done {
                    Ok(()) => (),
                    Err(error) if error.is::<SignInRequired>() => writeln!(input, "signin")?,
                    Err(_) => writeln!(input, "unavailable")?,
                }
            }
            Ok(())
        });
        Self { prefix, requests }
    }

    pub(crate) fn receive(&self, line: &str) -> bool {
        if let Some(command) = line.trim_end().strip_prefix(&self.prefix) {
            if command.len() <= 40 {
                let _ = self.requests.try_send(command.to_owned());
            }
            return true;
        }
        // Never persist malformed or interleaved control frames.
        line.contains("GORE-PLAY-")
    }
}

fn dispatch(
    root: &Path,
    request: &str,
    secrets: &Mutex<Vec<Zeroizing<String>>>,
    input: &mut impl Write,
) -> Result<()> {
    if request == "list" {
        let list = list_accounts(root)?;
        writeln!(input, "list {}", serde_json::to_string(&list.accounts)?)?;
        return Ok(());
    }
    let session: Session = if request == "add" {
        accounts::add_during_play(root)?
    } else {
        let (action, id) = request.split_once(' ').context("Missing account")?;
        ensure!(matches!(action, "switch" | "renew"), "Unsupported request");
        let auth = OnlineAuth::configure(ProviderKind::Legacy, SignInUi::Auto)?.context("Sign-in unavailable")?;
        let provider = auth.0.as_ref();
        provider.prepare(root)?;
        accounts::session(provider, root, &auth_client()?, id, false, action == "switch")?
    };
    ensure!(!session.access_token.contains(['\r','\n']), "Invalid game session");
    {
        let mut known = secrets.lock().expect("session redaction lock");
        if request.starts_with("renew ") && known.last().is_some_and(|last| last.as_str()==session.access_token) {
            drop(known);
            writeln!(input, "current")?;
            return Ok(());
        }
        if !known.last().is_some_and(|s| s.as_str() == session.access_token) {
            known.retain(|s| s.as_str()!=session.access_token);
            known.push(Zeroizing::new(session.access_token.clone()));
        }
    }
    writeln!(input, "session {} {} {}", session.id, session.name, session.access_token)?;
    Ok(())
}

#[cfg(all(test, windows))]
mod tests {
    use super::*;

    /// Opens the real sign-in page the way the running game does, twice. Close both windows by hand or by script.
    #[test]
    #[ignore = "opens the Microsoft sign-in window; close it to finish"]
    fn add_from_the_game_opens_sign_in_on_the_worker() -> Result<()> {
        let root = tempfile::tempdir()?;
        let secrets = Mutex::new(Vec::new());
        for _ in 0..2 {
            let answer = thread::scope(|scope| scope.spawn(|| dispatch(root.path(), "add", &secrets, &mut Vec::new())).join());
            let error = answer.expect("the sign-in window must not panic off the main thread").unwrap_err();
            assert!(error.to_string().contains("canceled"), "{error:#}");
        }
        Ok(())
    }
}
