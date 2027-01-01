// SPDX-License-Identifier: GPL-3.0-only
use serde_json::{json, Value};
use std::time::Duration;
use time::OffsetDateTime;
use ureq::{
    http::Request,
    tls::{RootCerts, TlsConfig, TlsProvider},
};

pub type Result<T> = std::result::Result<T, &'static str>;
pub const SERVICE: &str = "Could not reach JUMPFLIX. Please try again.";
pub const EXPIRED: &str = "Your session expired. Please sign in again.";
pub const MERGE: &str = "resolution=merge-duplicates,return=minimal";
pub const IGNORE: &str = "resolution=ignore-duplicates,return=minimal";

pub struct Api {
    pub origin: String,
    pub(crate) site: String,
    pub(crate) key: String,
    pub agent: ureq::Agent,
}
pub struct Session {
    token: String,
    pub(crate) refresh: String,
    expires: i64,
    pub owner: String,
    pub profile: Value,
}

impl Api {
    pub fn new() -> Self {
        let config: Value =
            serde_json::from_str(include_str!("../../app/src/main/assets/auth-config.json"))
                .unwrap();
        let origin = config["url"].as_str().unwrap().trim_end_matches('/');
        assert!(origin.starts_with("https://"));
        Self {
            origin: origin.to_owned(),
            site: "https://www.jumpflix.tv".to_owned(),
            key: config["publishableKey"].as_str().unwrap().to_owned(),
            agent: ureq::Agent::config_builder()
                .max_redirects(0)
                .http_status_as_error(false)
                .timeout_global(Some(Duration::from_secs(12)))
                .tls_config(
                    TlsConfig::builder()
                        .provider(TlsProvider::NativeTls)
                        .root_certs(RootCerts::PlatformVerifier)
                        .build(),
                )
                .build()
                .into(),
        }
    }

    pub fn request(
        &self,
        user: Option<&Session>,
        method: &str,
        path: &str,
        body: Value,
        prefer: &str,
    ) -> Result<Value> {
        let community = path.starts_with("/api/mobile/v1/community");
        let origin = if community { &self.site } else { &self.origin };
        let mut req = Request::builder()
            .method(method)
            .uri(format!("{origin}{path}"))
            .header("Accept", "application/json");
        if !community {
            req = req.header("apikey", &self.key);
        }
        if let Some(session) = user {
            req = req.header("Authorization", format!("Bearer {}", session.token));
        }
        if !prefer.is_empty() {
            req = req.header("Prefer", prefer);
        }
        let payload = if body.is_null() {
            Vec::new()
        } else {
            req = req.header("Content-Type", "application/json");
            serde_json::to_vec(&body).map_err(|_| SERVICE)?
        };
        let mut response = self
            .agent
            .run(req.body(payload).map_err(|_| SERVICE)?)
            .map_err(|_| SERVICE)?;
        let status = response.status();
        let bytes = response
            .body_mut()
            .with_config()
            .limit(4_194_304)
            .read_to_vec()
            .map_err(|_| SERVICE)?;
        if !status.is_success() {
            let error: Value = serde_json::from_slice(&bytes).unwrap_or_default();
            return Err(match (status.as_u16(), error["error_code"].as_str()) {
                (400, _) if community => "Check the name, Instagram handle or YouTube channel.",
                (409, _) if community => "Could not change the list. Reopen it and try again.",
                (429, _) => "Too many requests. Please wait a moment.",
                (_, Some("email_not_confirmed")) => "Confirm your email before signing in.",
                (_, Some("identity_already_exists")) => {
                    "This Google account is already linked to another account."
                }
                (_, Some("manual_linking_disabled")) => "Google linking is unavailable.",
                (400 | 401 | 403 | 422, _) if path.ends_with("grant_type=password") => {
                    "Check your email and password."
                }
                (400 | 401 | 403, _)
                    if path.ends_with("grant_type=refresh_token") || status.as_u16() == 401 =>
                {
                    EXPIRED
                }
                _ => SERVICE,
            });
        }
        if bytes.is_empty() {
            Ok(Value::Null)
        } else {
            serde_json::from_slice(&bytes).map_err(|_| SERVICE)
        }
    }

    pub fn login(&self, grant: &str, body: Value) -> Result<Session> {
        let result = self.request(
            None,
            "POST",
            &format!("/auth/v1/token?grant_type={grant}"),
            body,
            "",
        )?;
        let user = &result["user"];
        let owner = user["id"]
            .as_str()
            .filter(|s| !s.is_empty() && s.bytes().all(|c| c.is_ascii_alphanumeric() || c == b'-'))
            .ok_or(SERVICE)?;
        let email = user["email"].as_str().unwrap_or("");
        let meta = &user["user_metadata"];
        let name = ["display_name", "full_name"]
            .iter()
            .find_map(|k| meta[*k].as_str().filter(|v| !v.is_empty()))
            .unwrap_or_else(|| email.split('@').next().unwrap_or(""));
        let google = user["identities"]
            .as_array()
            .map(|ids| ids.iter().any(|id| id["provider"] == "google"))
            .unwrap_or_else(|| {
                user["app_metadata"]["providers"]
                    .as_array()
                    .is_some_and(|ids| ids.iter().any(|p| p == "google"))
            });
        Ok(Session {
            token: result["access_token"]
                .as_str()
                .filter(|s| !s.is_empty())
                .ok_or(SERVICE)?
                .into(),
            refresh: result["refresh_token"]
                .as_str()
                .filter(|s| !s.is_empty())
                .ok_or(SERVICE)?
                .into(),
            expires: result["expires_at"].as_i64().unwrap_or_else(|| {
                OffsetDateTime::now_utc().unix_timestamp()
                    + result["expires_in"].as_i64().unwrap_or(0)
            }),
            owner: owner.into(),
            profile: json!({"id":owner,"name":name,"email":email,"google":google}),
        })
    }

    pub fn renew(&self, user: &mut Session) -> Result<bool> {
        if user.expires <= OffsetDateTime::now_utc().unix_timestamp() + 60 {
            let new = self.login("refresh_token", json!({"refresh_token":user.refresh}))?;
            if new.owner != user.owner {
                return Err(EXPIRED);
            }
            *user = new;
            return Ok(true);
        }
        Ok(false)
    }

    pub fn rest(
        &self,
        user: &Session,
        method: &str,
        path: &str,
        data: Value,
        prefer: &str,
    ) -> Result<Value> {
        self.request(
            Some(user),
            method,
            &format!("/rest/v1/{path}"),
            data,
            prefer,
        )
    }
    pub fn rows(&self, user: &Session, path: &str) -> Result<Vec<Value>> {
        let mut rows = Vec::new();
        for page in 0..100 {
            let query = format!("{path}&limit=500&offset={}", page * 500);
            let mut result = if path.starts_with("rpc/") {
                self.rest(user, "POST", &query, json!({"target_user":user.owner}), "")?
            } else {
                self.rest(user, "GET", &query, Value::Null, "")?
            };
            let batch = result.as_array_mut().ok_or(SERVICE)?;
            let end = batch.len() < 500;
            rows.append(batch);
            if end {
                return Ok(rows);
            }
        }
        Err(SERVICE)
    }
}
