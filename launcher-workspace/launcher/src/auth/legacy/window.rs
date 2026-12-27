//! Windows sign-in surface. Only the OAuth return URL crosses back into Rust.
use super::{Callback, DESKTOP_REDIRECT, parse_desktop_callback};
use anyhow::{Context, Result, bail, ensure};
use reqwest::Url;
use std::{
    cell::RefCell,
    rc::Rc,
    time::{Duration, Instant},
};
use tao::{
    dpi::LogicalSize,
    event::{Event, WindowEvent},
    event_loop::{ControlFlow, EventLoopBuilder},
    platform::run_return::EventLoopExtRunReturn,
    window::WindowBuilder,
};
use wry::{NewWindowResponse, WebContext, WebViewBuilder};
use zeroize::Zeroizing;

pub(super) fn sign_in(authorize: &str, state: &str) -> Result<Zeroizing<String>> {
    ensure!(
        Url::parse(authorize)?.scheme() == "https",
        "Microsoft sign-in requires HTTPS"
    );
    run(Page::Url(authorize), state, Duration::from_secs(300))
}

enum Page<'a> {
    Url(&'a str),
    #[cfg(test)]
    Html {
        content: &'a str,
        visible: bool,
    },
}

#[cfg(test)]
pub(super) fn test_redirect(target: &str, state: &str) -> Result<Zeroizing<String>> {
    let target = target.replace('&', "&amp;").replace('\'', "&#39;");
    let html = format!(
        "<meta http-equiv='refresh' content='0;url={target}'><p>Gore automatic callback test</p>"
    );
    run(
        Page::Html {
            content: &html,
            visible: false,
        },
        state,
        Duration::from_secs(15),
    )
}

// None means normal navigation; Some means this is the desktop OAuth return.
// Never include a return URL or authorization code in an error or a log message.
fn returned_code(target: &str, state: &str) -> Option<Result<Zeroizing<String>>> {
    let url = Url::parse(target).ok()?;
    let redirect = Url::parse(DESKTOP_REDIRECT).expect("constant Microsoft redirect");
    if url.origin() != redirect.origin() || url.path() != redirect.path() {
        return None;
    }
    Some(match parse_desktop_callback(target, state) {
        Callback::Code(code) => Ok(code),
        Callback::Declined => Err(anyhow::anyhow!("Microsoft sign-in was declined")),
        Callback::Invalid => Err(anyhow::anyhow!(
            "invalid Microsoft return URL or sign-in state; sign in again"
        )),
    })
}

fn run(page: Page<'_>, state: &str, timeout: Duration) -> Result<Zeroizing<String>> {
    let mut event_builder = EventLoopBuilder::<()>::with_user_event();
    {
        // Adding an account from the running game signs in on that game's account worker, not on the
        // main thread. Everything below lives and dies on this one thread.
        use tao::platform::windows::EventLoopBuilderExtWindows;
        event_builder.with_any_thread(true);
    }
    let mut events = event_builder.build();
    let window = WindowBuilder::new()
        .with_title("Microsoft sign-in - Gore Client")
        .with_inner_size(LogicalSize::new(480.0, 680.0))
        .with_min_inner_size(LogicalSize::new(360.0, 480.0))
        .with_visible(false)
        .build(&events)
        .context("open the Microsoft sign-in window")?;
    // Keep cookies/cache out of the project and the user's regular browser profile.
    let profile = tempfile::tempdir().context("create the sign-in browser profile")?;
    let mut context = WebContext::new(Some(profile.path().to_path_buf()));
    let completed = Rc::new(RefCell::new(None));
    let navigation_result = Rc::clone(&completed);
    let state = Zeroizing::new(state.to_owned());
    let proxy = events.create_proxy();
    let builder = WebViewBuilder::new_with_web_context(&mut context)
        .with_incognito(true)
        .with_devtools(false)
        .with_new_window_req_handler(|_, _| NewWindowResponse::Deny)
        .with_download_started_handler(|_, _| false)
        .with_navigation_handler(move |target| {
            // Wry loads test-only with_html fixtures through a data URL on Windows.
            #[cfg(test)]
            if target.starts_with("data:text/html;") {
                return true;
            }
            if navigation_result.borrow().is_some() {
                return false;
            }
            if let Some(result) = returned_code(&target, &state) {
                *navigation_result.borrow_mut() = Some(result);
                let _ = proxy.send_event(());
                // Intercept before the code is sent to, or rendered by, the desktop page.
                return false;
            }
            target == "about:blank" || Url::parse(&target).is_ok_and(|url| url.scheme() == "https")
        });
    let (builder, visible) = match page {
        Page::Url(url) => (builder.with_url(url), true),
        #[cfg(test)]
        Page::Html { content, visible } => (builder.with_html(content), visible),
    };
    let webview = builder.build(&window).context(
        "start the Microsoft sign-in browser; install Microsoft Edge WebView2 Runtime, or retry with --auth-ui manual",
    )?;
    if visible {
        window.set_visible(true);
        // Windows does not hand the focus to us while the game has it, so go to the front of the pile once.
        window.set_always_on_top(true);
        window.set_always_on_top(false);
        window.set_focus();
    }
    let window_id = window.id();
    let mut surface = Some((webview, window));
    let deadline = Instant::now() + timeout;
    let mut close_deadline = None;
    let mut canceled = false;
    let mut destroyed = false;
    events.run_return(|event, _, control| {
        let now = Instant::now();
        if let Event::WindowEvent {
            window_id: event_id,
            event,
            ..
        } = event
            && event_id == window_id
        {
            match event {
                WindowEvent::CloseRequested if surface.is_some() => canceled = true,
                WindowEvent::Destroyed => {
                    destroyed = true;
                    *control = ControlFlow::Exit;
                    return;
                }
                _ => (),
            }
        }
        if let Some(close_deadline) = close_deadline {
            *control = if now >= close_deadline {
                ControlFlow::Exit
            } else {
                ControlFlow::WaitUntil(close_deadline)
            };
            return;
        }
        *control = ControlFlow::WaitUntil(deadline);
        if (canceled || completed.borrow().is_some() || now >= deadline)
            && let Some((webview, window)) = surface.take()
        {
            // Tao posts a Windows message when dropping the window. Keep pumping
            // messages until Windows has destroyed the native window.
            window.set_visible(false);
            drop(webview);
            drop(window);
            let closing = Instant::now() + Duration::from_secs(5);
            close_deadline = Some(closing);
            *control = ControlFlow::WaitUntil(closing);
        }
    });
    ensure!(
        destroyed,
        "Windows did not close the Microsoft sign-in window"
    );
    drop(context);
    if let Some(result) = completed.borrow_mut().take() {
        return result;
    }
    if canceled {
        bail!("Microsoft sign-in was canceled");
    }
    bail!("Microsoft sign-in timed out")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_microsoft_desktop_returns_complete_the_window() {
        assert!(returned_code("https://login.live.com/login.srf", "test").is_none());
        assert!(
            returned_code(
                "https://login.live.com.evil.test/oauth20_desktop.srf?code=secret&state=test",
                "test"
            )
            .is_none()
        );
        let code = returned_code(
            &format!("{DESKTOP_REDIRECT}?code=fixture%2Bcode&state=test"),
            "test",
        )
        .unwrap()
        .unwrap();
        assert_eq!(code.as_str(), "fixture+code");
        for query in [
            "code=secret&state=wrong",
            "code=secret&state=test&state=test",
            "code=secret&error=denied&state=test",
            "code=secret",
        ] {
            let error = returned_code(&format!("{DESKTOP_REDIRECT}?{query}"), "test")
                .unwrap()
                .unwrap_err();
            assert!(!error.to_string().contains("secret"));
        }
        assert_eq!(
            returned_code(
                &format!("{DESKTOP_REDIRECT}?error=access_denied&state=test"),
                "test"
            )
            .unwrap()
            .unwrap_err()
            .to_string(),
            "Microsoft sign-in was declined"
        );
    }

    #[test]
    #[ignore = "opens a native WebView2 window; run individually on a Windows desktop"]
    fn popup_captures_redirect_and_returns_to_launcher() -> Result<()> {
        let code = test_redirect(
            &format!("{DESKTOP_REDIRECT}?code=fixture-code&state=test"),
            "test",
        )?;
        assert_eq!(code.as_str(), "fixture-code");
        Ok(())
    }

    #[test]
    #[ignore = "opens a native WebView2 window; run individually on a Windows desktop"]
    fn popup_rejects_a_wrong_state() {
        let html = format!(
            "<meta http-equiv='refresh' content='0;url={DESKTOP_REDIRECT}?code=secret&amp;state=wrong'>"
        );
        let error = run(
            Page::Html {
                content: &html,
                visible: false,
            },
            "test",
            Duration::from_secs(15),
        )
        .unwrap_err();
        assert_eq!(
            error.to_string(),
            "invalid Microsoft return URL or sign-in state; sign in again"
        );
    }

    #[test]
    #[ignore = "opens a native WebView2 window; run individually on a Windows desktop"]
    fn popup_times_out() {
        let error = run(
            Page::Html {
                content: "<p>Gore timeout test</p>",
                visible: false,
            },
            "test",
            Duration::from_millis(250),
        )
        .unwrap_err();
        assert_eq!(error.to_string(), "Microsoft sign-in timed out");
    }

    #[test]
    #[ignore = "interactive desktop check: close the test window"]
    fn popup_close_cancels_sign_in() {
        let error = run(
            Page::Html {
                content: "<p>Local Gore interface test. Close this window to cancel.</p>",
                visible: true,
            },
            "test",
            Duration::from_secs(120),
        )
        .unwrap_err();
        assert_eq!(error.to_string(), "Microsoft sign-in was canceled");
    }

    #[test]
    #[ignore = "interactive desktop check: click Continue, or close the window to cancel"]
    fn popup_interactive_smoke() -> Result<()> {
        let html = format!(
            "<!doctype html><meta name='viewport' content='width=device-width'><style>body{{font:16px system-ui;background:#f7f7f7;color:#202020;margin:48px 32px}}main{{background:white;padding:32px;border:1px solid #ddd}}h1{{font-size:24px}}a{{display:block;background:#0067b8;color:white;padding:12px;text-align:center;text-decoration:none;margin-top:28px}}</style><main><h1>Gore sign-in window</h1><p>This is a local interface test. No Microsoft account or password is needed.</p><p>Continue to verify that the window closes and returns control to the launcher.</p><a href='{DESKTOP_REDIRECT}?code=fixture-code&amp;state=test'>Continue</a></main>"
        );
        let code = run(
            Page::Html {
                content: &html,
                visible: true,
            },
            "test",
            Duration::from_secs(120),
        )?;
        assert_eq!(code.as_str(), "fixture-code");
        Ok(())
    }
}
