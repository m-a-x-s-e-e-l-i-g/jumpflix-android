// SPDX-License-Identifier: GPL-3.0-only
use crate::api::{Api, Result, Session, IGNORE, MERGE, SERVICE};
use serde_json::{json, Value};
use std::collections::BTreeMap;
use time::{format_description::well_known::Rfc3339, OffsetDateTime};

pub type History = BTreeMap<String, Value>;
const INVALID: &str = "Invalid film or episode.";

// Match Android/Java UUID.nameUUIDFromBytes for the single private list.
fn list_id(owner: &str) -> String {
    let mut bytes = md5::compute(format!("tv.jumpflix/my-list/{owner}")).0;
    bytes[6] = (bytes[6] & 15) | 0x30;
    bytes[8] = (bytes[8] & 63) | 0x80;
    let h = format!("{:032x}", u128::from_be_bytes(bytes));
    format!(
        "{}-{}-{}-{}-{}",
        &h[..8],
        &h[8..12],
        &h[12..16],
        &h[16..20],
        &h[20..]
    )
}

pub fn media_number(id: &str) -> Result<u64> {
    let (kind, n) = id.split_once(':').ok_or(INVALID)?;
    if !matches!(kind, "series" | "movie")
        || n.starts_with('0')
        || !n.bytes().all(|c| c.is_ascii_digit())
    {
        return Err(INVALID);
    }
    n.parse().map_err(|_| INVALID)
}

pub fn canonical(id: &str) -> Result<String> {
    let parts: Vec<_> = id.splitn(3, ':').collect();
    if parts.len() < 2 || id.len() > 2048 || id.chars().any(char::is_control) {
        return Err(INVALID);
    }
    let base = format!("{}:{}", parts[0], parts[1]);
    media_number(&base)?;
    if parts[0] == "movie" || parts.len() == 2 {
        return Ok(base);
    }
    let (_, ep) = id.split_once(":ep:").ok_or(INVALID)?;
    let ep = ep.strip_prefix("yt:").unwrap_or(ep);
    if ep.is_empty() {
        return Err(INVALID);
    }
    Ok(format!("{base}:ep:{ep}"))
}

fn normalize(rows: Vec<Value>) -> History {
    let mut result = History::new();
    for row in rows {
        let Some(id) = row["media_id"].as_str() else {
            continue;
        };
        let Ok(key) = canonical(id) else { continue };
        let seen = row["is_watched"] == true;
        let pos = row["position_seconds"].as_u64().unwrap_or(0);
        let duration = row["duration_seconds"].as_u64().unwrap_or(0);
        if !seen && (pos < 10 || pos as f64 >= duration as f64 * 0.85) {
            continue;
        }
        let timestamp = row["watched_at"]
            .as_str()
            .and_then(|v| OffsetDateTime::parse(v, &Rfc3339).ok())
            .map(|v| v.unix_timestamp())
            .unwrap_or_default();
        if let Some(old) = result.get(&key) {
            let already = old["seen"] == true;
            if (already && !seen)
                || (seen == already && old["time"].as_i64().unwrap_or_default() >= timestamp)
            {
                continue;
            }
        }
        result.insert(
            key,
            json!({"seen":seen,"time":timestamp,"position":pos,"duration":duration}),
        );
    }
    result
}

pub struct Update {
    pub id: String,
    pub key: String,
    pub seen: bool,
    pub fields: Value,
}
impl Update {
    pub fn from_command(command: &Value) -> Result<Option<Self>> {
        let id = command["media"].as_str().ok_or(INVALID)?;
        let key = canonical(id)?;
        if key.starts_with("series:") && !key.contains(":ep:") {
            return Err(INVALID);
        }
        let manual = command["op"] == "watched";
        let pos = command["position"].as_f64().unwrap_or_default();
        let duration = command["duration"].as_f64().unwrap_or_default();
        if !manual && (pos <= 0. || duration <= 0. || pos > duration || duration > 604800.) {
            return Err(INVALID);
        }
        let seen = manual || pos >= duration * 0.85;
        if !seen && pos < 10. {
            return Ok(None);
        }
        let fields = json!({"position_seconds":pos as u64,"duration_seconds":duration as u64,
            "percent_watched":if manual {100.} else {100.*pos/duration},
            "watched_at":OffsetDateTime::now_utc().format(&Rfc3339).map_err(|_|SERVICE)?});
        Ok(Some(Self {
            id: id.into(),
            key,
            seen,
            fields,
        }))
    }
}

impl Api {
    pub fn history(&self, u: &Session) -> Result<History> {
        let rows=self.rows(u,&format!("watch_history?user_id=eq.{}&status=eq.active&select=media_id,position_seconds,duration_seconds,watched_at,is_watched&order=media_id.asc",u.owner))?;
        Ok(normalize(rows))
    }
    pub fn record(&self, u: &Session, update: &Update) -> Result<bool> {
        let mut data = update.fields.clone();
        let encoded =
            |s: &str| url::form_urlencoded::byte_serialize(s.as_bytes()).collect::<String>();
        let where_id = |id: &str| {
            format!(
                "watch_history?user_id=eq.{}&media_id=eq.{}&status=eq.active",
                u.owner,
                encoded(id)
            )
        };
        if update.seen {
            for id in
                std::iter::once(&update.id).chain((update.id != update.key).then_some(&update.key))
            {
                let rows = self.rest(
                    u,
                    "GET",
                    &format!("{}&is_watched=eq.true&select=media_id", where_id(id)),
                    Value::Null,
                    "",
                )?;
                if !rows.as_array().ok_or(SERVICE)?.is_empty() {
                    return Ok(false);
                }
            }
        } else {
            // A newer position or a completed row on another device always wins.
            let path = format!(
                "{}&is_watched=eq.false&watched_at=lt.{}&select=media_id",
                where_id(&update.id),
                encoded(data["watched_at"].as_str().ok_or(SERVICE)?)
            );
            let rows = self.rest(u, "PATCH", &path, data.clone(), "return=representation")?;
            if !rows.as_array().ok_or(SERVICE)?.is_empty() {
                return Ok(false);
            }
        }
        data["user_id"] = json!(u.owner);
        data["media_id"] = json!(update.id);
        data["status"] = json!("active");
        data["media_type"] = json!(if update.key.starts_with("series:") {
            "episode"
        } else {
            "movie"
        });
        data["is_watched"] = json!(update.seen);
        self.rest(
            u,
            "POST",
            "watch_history?on_conflict=user_id,media_id",
            data,
            if update.seen { MERGE } else { IGNORE },
        )?;
        Ok(update.seen)
    }
    fn private_list(&self, u: &Session, create: bool) -> Result<Option<String>> {
        let id = list_id(&u.owner);
        let lookup = || {
            self.rest(
                u,
                "GET",
                &format!(
                    "profile_lists?select=is_public&id=eq.{id}&user_id=eq.{}",
                    u.owner
                ),
                Value::Null,
                "",
            )
        };
        let mut rows = lookup()?;
        if rows.as_array().ok_or(SERVICE)?.is_empty() {
            if !create {
                return Ok(None);
            }
            self.rest(
                u,
                "POST",
                "profile_lists?on_conflict=id",
                json!({"id":id,"user_id":u.owner,"title":"My list","is_public":false}),
                IGNORE,
            )?;
            rows = lookup()?;
        }
        if rows[0]["is_public"] != false {
            return Err("My list must be private before it can sync.");
        }
        Ok(Some(id))
    }
    pub fn saved(&self, u: &Session) -> Result<Vec<String>> {
        let Some(list) = self.private_list(u, false)? else {
            return Ok(vec![]);
        };
        Ok(self.rows(u,&format!("profile_list_items?select=media_id,media:media_items(type)&list_id=eq.{list}&order=added_at.desc,media_id.asc"))?.iter()
            .filter_map(|row|{let id=format!("{}:{}",row["media"]["type"].as_str()?,row["media_id"].as_u64()?);media_number(&id).ok().map(|_|id)}).collect())
    }
    pub fn save(&self, u: &Session, id: &str, add: bool) -> Result<()> {
        let media = media_number(id)?;
        let Some(list) = self.private_list(u, add)? else {
            return Ok(());
        };
        if add {
            self.rest(
                u,
                "POST",
                "profile_list_items?on_conflict=list_id,media_id",
                json!({"list_id":list,"media_id":media}),
                IGNORE,
            )?;
        } else {
            self.rest(
                u,
                "DELETE",
                &format!("profile_list_items?list_id=eq.{list}&media_id=eq.{media}"),
                Value::Null,
                "",
            )?;
        }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn history_merges_providers_and_keeps_episodes_separate() {
        let rows = normalize(vec![
            json!({"media_id":"movie:9:yt:old","is_watched":true}),
            json!({"media_id":"movie:9:vimeo:42","position_seconds":33,"duration_seconds":90}),
            json!({"media_id":"series:4:season:2:ep:yt:abc","position_seconds":22,"duration_seconds":90}),
        ]);
        assert_eq!(rows["movie:9"]["seen"], true);
        assert_eq!(rows["series:4:ep:abc"]["position"], 22);
        assert!(!rows.contains_key("series:4"));
    }
    #[test]
    fn thresholds_match_android() {
        for (pos, expected) in [
            (9, None),
            (10, Some(false)),
            (84, Some(false)),
            (85, Some(true)),
        ] {
            let change = Update::from_command(
                &json!({"media":"movie:2:yt:a","position":pos,"duration":100}),
            )
            .unwrap();
            assert_eq!(change.map(|u| u.seen), expected);
        }
        assert!(media_number("movie:2&user_id=other").is_err());
    }
}
