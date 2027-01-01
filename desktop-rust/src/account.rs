// SPDX-License-Identifier: GPL-3.0-only
// One worker owns all credentials and orders writes, refreshes and sign-out.
use crate::{
    api::{Api, Result, Session, EXPIRED, MERGE, SERVICE},
    history::{media_number, Update},
    oauth,
    vault::Vault,
};
use serde_json::{json, Value};
use std::{collections::BTreeMap, sync::atomic::AtomicBool};
use time::OffsetDateTime;

#[derive(Default)]
pub struct Account {
    user: Option<Session>,
    pub(crate) vault: Vault,
    remember: bool,
    warning: Option<&'static str>,
    state: Value,
    pending: BTreeMap<String, Update>,
}

fn feedback(api: &Api, u: &Session, table: &str, field: &str) -> Result<Value> {
    let rows = api.rows(
        u,
        &format!(
            "{table}?user_id=eq.{}&select=media_id,{field}&order=created_at.desc,media_id.asc",
            u.owner
        ),
    )?;
    let mut result = json!({});
    for row in rows {
        if let Some(n) = row["media_id"].as_u64() {
            result[n.to_string()] = row[field].clone();
        }
    }
    Ok(result)
}
fn stats(api: &Api, u: &Session) -> Result<Value> {
    let mut v = api.rest(
        u,
        "POST",
        "rpc/user_stats_overview",
        json!({"target_user":u.owner}),
        "",
    )?;
    if v["found"] != true {
        return Err(SERVICE);
    }
    let mut counts = [0u64; 4];
    for row in api.rows(
        u,
        &format!(
            "content_suggestions?select=status,xp_units&created_by=eq.{}&order=id.asc",
            u.owner
        ),
    )? {
        match row["status"].as_str() {
            Some("approved") => {
                counts[0] += 1;
                counts[3] += row["xp_units"].as_u64().unwrap_or(1).max(1);
            }
            Some("pending") => counts[1] += 1,
            Some("declined" | "rejected") => counts[2] += 1,
            _ => {}
        }
    }
    v["contributions"] =
        json!({"approved":counts[0],"pending":counts[1],"declined":counts[2],"units":counts[3]});
    v["points"] = json!(
        v["watched_items"].as_u64().unwrap_or(0) * 5
            + v["ratings_count"].as_u64().unwrap_or(0) * 15
            + v["reviews_count"].as_u64().unwrap_or(0) * 25
            + counts[3] * 10
    );
    Ok(v)
}

impl Account {
    fn persist(&mut self) {
        if let Some(user) = &self.user {
            if self.remember {
                if let Err(message) = self.vault.save(&user.owner, &user.refresh) {
                    self.remember = false;
                    self.warning = Some(self.vault.clear().err().unwrap_or(message));
                }
            }
        }
    }

    fn renew(&mut self, api: &Api) -> Result<()> {
        let user = self.user.as_mut().ok_or(EXPIRED)?;
        match api.renew(user) {
            Ok(true) => {
                self.state["profile"] = user.profile.clone();
                self.persist();
            }
            Ok(false) => {}
            Err(EXPIRED) => {
                self.user = None;
                self.state = Value::Null;
                self.pending.clear();
                self.forget()?;
                return Err(EXPIRED);
            }
            Err(message) => return Err(message),
        }
        Ok(())
    }

    fn forget(&mut self) -> Result<()> {
        self.remember = false;
        self.vault.clear()
    }

    fn restore(&mut self, api: &Api) -> Result<()> {
        if self.user.is_some() {
            return Ok(());
        }
        let result = self.vault.read().and_then(|saved| {
            let Some((owner, refresh)) = saved else {
                return Ok(None);
            };
            let session = api.login("refresh_token", json!({"refresh_token":refresh}))?;
            if session.owner != owner {
                return Err(EXPIRED);
            }
            Ok(Some(session))
        });
        match result {
            Ok(None) => return Ok(()),
            Err(EXPIRED) => {
                self.forget()?;
                return Err(EXPIRED);
            }
            Err(message) => return Err(message),
            Ok(Some(session)) => {
                self.remember = true;
                self.state = json!({"profile":session.profile});
                self.user = Some(session);
                self.persist();
            }
        }
        self.load(api)
    }

    fn load(&mut self, api: &Api) -> Result<()> {
        self.flush(api)?;
        let u = self.user.as_ref().ok_or(EXPIRED)?;
        let mut error = None;
        for (field, result) in [
            ("history", api.history(u).map(|h| json!(h))),
            ("saved", api.saved(u).map(|s| json!(s))),
            ("stats", stats(api, u)),
            ("ratings", feedback(api, u, "ratings", "rating")),
            ("reviews", feedback(api, u, "reviews", "body")),
        ] {
            match result {
                Ok(data) => self.state[field] = data,
                Err(message) => {
                    error.get_or_insert(message);
                }
            }
        }
        error.map_or(Ok(()), Err)
    }
    pub fn flush(&mut self, api: &Api) -> Result<()> {
        if self.pending.is_empty() {
            return Ok(());
        }
        self.renew(api)?;
        let u = self.user.as_ref().ok_or(EXPIRED)?;
        let mut refresh = false;
        while let Some((key, value)) = self.pending.first_key_value() {
            let added = api
                .record(u, value)
                .map_err(|_| "Progress sync pending. Retry from Account.")?;
            refresh |= added || value.seen;
            self.state["history"][key] = json!({"seen":value.seen,"position":value.fields["position_seconds"],
                "duration":value.fields["duration_seconds"],"time":OffsetDateTime::now_utc().unix_timestamp()});
            self.pending.pop_first();
        }
        if refresh {
            self.state["stats"] = stats(api, u)?;
        }
        Ok(())
    }
    fn execute(&mut self, api: &Api, c: &Value, cancel: &AtomicBool) -> Result<()> {
        let op = c["op"].as_str().ok_or(SERVICE)?;
        if op == "resumeSession" {
            return self.restore(api);
        }
        if c["owner"].as_str() != self.user.as_ref().map(|u| u.owner.as_str()) {
            return Err(EXPIRED);
        }
        match op {
            "login" | "google" | "link" => {
                if (op == "link") != self.user.is_some() {
                    return Err(EXPIRED);
                }
                if self.user.is_some() {
                    self.renew(api)?;
                    self.flush(api)?;
                }
                let session = if op == "login" {
                    let email = c["email"].as_str().ok_or(SERVICE)?.trim();
                    let password = c["password"].as_str().ok_or(SERVICE)?;
                    api.login("password", json!({"email":email,"password":password}))?
                } else {
                    oauth::google(api, self.user.as_ref(), cancel)?
                };
                if op != "link" {
                    self.remember = c["remember"] == true;
                    if !self.remember {
                        self.vault.clear()?;
                    }
                }
                self.state = json!({"profile":session.profile});
                self.user = Some(session);
                self.persist();
                return self.load(api);
            }
            "logout" => {
                let forgotten = self.forget();
                let flushed = self.flush(api);
                let old = self.user.take().ok_or(EXPIRED)?;
                self.state = Value::Null;
                self.pending.clear();
                let result = api.request(
                    Some(&old),
                    "POST",
                    "/auth/v1/logout?scope=local",
                    json!({}),
                    "",
                );
                forgotten?;
                if flushed.is_err() {
                    return Err("Signed out. Recent progress could not be uploaded.");
                }
                return result
                    .map(|_| ())
                    .map_err(|_| "Signed out locally. The server could not revoke the session.");
            }
            _ => {}
        }
        // Queue playback before any network request, including an expired token refresh.
        if op == "watched" || op == "progress" {
            if !self.state["history"].is_object() {
                return Err("Load your history before saving progress.");
            }
            let Some(update) = Update::from_command(c)? else {
                return Ok(());
            };
            if self.state["history"][&update.key]["seen"] == true {
                return Ok(());
            }
            if !self.pending.get(&update.key).is_some_and(|p| p.seen) {
                self.pending.insert(update.key.clone(), update);
            }
            return self.flush(api);
        }
        self.renew(api)?;
        if op == "retryProgress" {
            return self.flush(api);
        }
        if op == "refresh" {
            return self.load(api);
        }
        let u = self.user.as_ref().ok_or(EXPIRED)?;
        let id = c["id"].as_str().ok_or(SERVICE)?;
        let n = media_number(id)?;
        match op {
            "save" => {
                let saved = self.state["saved"]
                    .as_array_mut()
                    .ok_or("My list has not loaded.")?;
                let add = c["add"].as_bool().ok_or(SERVICE)?;
                api.save(u, id, add)?;
                saved.retain(|v| v != id);
                if add {
                    saved.insert(0, json!(id));
                }
            }
            "rating" | "review" => {
                let (table, key, value) = if op == "rating" {
                    let rating = c["value"]
                        .as_u64()
                        .filter(|n| (1..=10).contains(n))
                        .ok_or("Rate from 1 to 10.")?;
                    ("ratings", "rating", json!(rating))
                } else {
                    let body = c["value"].as_str().unwrap_or("").trim();
                    if body.is_empty() || body.encode_utf16().count() > 2000 {
                        return Err("Write a review of 1–2,000 characters.");
                    }
                    ("reviews", "body", json!(body))
                };
                if !self.state[table].is_object() {
                    return Err("Reload account activity before editing.");
                }
                let mut row = json!({"user_id":u.owner,"media_id":n});
                row[key] = value.clone();
                api.rest(
                    u,
                    "POST",
                    &format!("{table}?on_conflict=user_id,media_id"),
                    row,
                    MERGE,
                )?;
                self.state[table][n.to_string()] = value;
                self.state["stats"] = stats(api, u)?;
            }
            _ => return Err(SERVICE),
        }
        Ok(())
    }

    fn community(&mut self, api: &Api, cmd: &Value) -> Result<Value> {
        const PATH: &str = "/api/mobile/v1/community";
        let target = cmd["target"].as_str().ok_or(SERVICE)?;
        let change = &cmd["change"];
        if target != "me" {
            if !change.is_null()
                || (!target.is_empty()
                    && (target.len() != 36
                        || !target.bytes().all(|c| c.is_ascii_hexdigit() || c == b'-')))
            {
                return Err(SERVICE);
            }
            let path = if target.is_empty() {
                PATH.into()
            } else {
                format!("{PATH}?id={target}")
            };
            return api.request(None, "GET", &path, Value::Null, "");
        }
        let owner = self.user.as_ref().ok_or(EXPIRED)?;
        if cmd["owner"] != owner.owner {
            return Err(EXPIRED);
        }
        self.renew(api)?;
        let user = self.user.as_ref().ok_or(EXPIRED)?;
        if !change.is_null() {
            api.request(Some(user), "POST", PATH, change.clone(), "")?;
        }
        let loaded = api.request(Some(user), "GET", &format!("{PATH}?id=me"), Value::Null, "");
        if loaded.is_err() && !change.is_null() {
            return Err("Saved. Reopen this screen to refresh.");
        }
        let data = loaded?;
        if data["id"] != user.owner {
            return Err(EXPIRED);
        }
        Ok(data)
    }

    pub fn handle(&mut self, api: &Api, command: Value, cancel: &AtomicBool) -> Value {
        if command["op"] == "community" {
            let result = self.community(api, &command);
            return json!({"op":"community","request":command["request"].as_u64(),
                "data":result.as_ref().ok(),"error":result.as_ref().err(),
                "expired":command["target"]=="me" && self.user.is_none()});
        }
        let error = self.execute(api, &command, cancel).err();
        // Never echo credentials, the original command, or HTTP error bodies.
        json!({
            "op":command["op"],
            "account":self.state,
            "remember":self.remember,
            "pending":!self.pending.is_empty(),
            "error":self.warning.take().or(error)
        })
    }
}
