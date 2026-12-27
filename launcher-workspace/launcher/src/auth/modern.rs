use super::{
    Identity, MicrosoftTokens, OAuthError, Provider, ProviderKind, refresh_response, status,
};
use anyhow::{Result, bail};
use reqwest::blocking::Client;
use serde::Deserialize;
use std::time::{Duration, Instant};

const MSA: &str = "https://login.microsoftonline.com/consumers/oauth2/v2.0";
const SCOPE: &str = "XboxLive.signin offline_access";

pub(super) struct Modern(Identity);

#[derive(Deserialize)]
struct DeviceCode {
    device_code: String,
    user_code: String,
    expires_in: u64,
    interval: u64,
}

impl Modern {
    pub(super) fn new() -> Result<Self> {
        Ok(Self(Identity::from_env(
            ProviderKind::Modern,
            "GORE_MICROSOFT_CLIENT_ID",
        )?))
    }
}

impl Provider for Modern {
    fn identity(&self) -> &Identity {
        &self.0
    }

    fn sign_in(&self, client: &Client) -> Result<MicrosoftTokens> {
        device_login(client, &self.0.application_id)
    }

    fn refresh(&self, client: &Client, token: &str) -> Result<Option<MicrosoftTokens>> {
        refresh_response(
            client
                .post(format!("{MSA}/token"))
                .form(&[
                    ("grant_type", "refresh_token"),
                    ("client_id", self.0.application_id.as_str()),
                    ("scope", SCOPE),
                    ("refresh_token", token),
                ])
                .send()?,
        )
    }

    fn xbox_ticket_prefix(&self) -> &'static str {
        "d="
    }
}

fn device_login(client: &Client, client_id: &str) -> Result<MicrosoftTokens> {
    let device: DeviceCode = status(
        client
            .post(format!("{MSA}/devicecode"))
            .form(&[("client_id", client_id), ("scope", SCOPE)])
            .send()?,
        "Microsoft device authorization",
    )?
    .json()?;
    let start = Instant::now();
    let expires = Duration::from_secs(device.expires_in);
    let mut interval = Duration::from_secs(device.interval.max(1));
    eprintln!(
        "Sign in at https://www.microsoft.com/devicelogin using code {}",
        device.user_code
    );
    while expires.saturating_sub(start.elapsed()) > interval {
        std::thread::sleep(interval);
        let response = client
            .post(format!("{MSA}/token"))
            .form(&[
                ("grant_type", "urn:ietf:params:oauth:grant-type:device_code"),
                ("client_id", client_id),
                ("device_code", device.device_code.as_str()),
            ])
            .send()?;
        if response.status().is_success() {
            return Ok(response.json()?);
        }
        match response.json::<OAuthError>()?.error.as_str() {
            "authorization_pending" => {}
            "slow_down" => interval += Duration::from_secs(5),
            "authorization_declined" | "access_denied" => bail!("Microsoft sign-in was declined"),
            "expired_token" => break,
            _ => bail!("Microsoft sign-in failed during device token exchange"),
        }
    }
    bail!("Microsoft sign-in code expired")
}
