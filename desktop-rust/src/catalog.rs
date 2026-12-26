// SPDX-License-Identifier: GPL-3.0-only
use flate2::read::GzDecoder;
use serde_json::Value;
use std::{collections::HashSet, fs, io::Read, path::Path, time::Duration};
use ureq::tls::{RootCerts, TlsConfig, TlsProvider};

const LIMIT: u64 = 8 * 1024 * 1024;
type Result<T> = std::result::Result<T, Box<dyn std::error::Error>>;

fn parse(page: &str) -> Result<Value> {
    let json: Value = serde_json::from_str(page)?;
    if json["schemaVersion"] != 1 || !json["items"].is_array() {
        return Err("unsupported catalog".into());
    }
    Ok(json)
}

fn collect(mut fetch: impl FnMut(u64) -> Result<String>) -> Result<String> {
    let mut offset = 0;
    let mut items = Vec::new();
    let mut ids = HashSet::new();
    for _ in 0..100 {
        let mut page = parse(&fetch(offset)?)?;
        for mut film in page["items"].as_array_mut().unwrap().drain(..) {
            let id = film["id"].as_str().ok_or("missing id")?;
            if !ids.insert(id.to_owned()) || film["available"] == false {
                continue;
            }
            if !film["title"].is_string() {
                return Err("missing title".into());
            }
            film.as_object_mut().unwrap().retain(|key, _| {
                matches!(
                    key.as_str(),
                    "id" | "slug"
                        | "type"
                        | "title"
                        | "description"
                        | "thumbnail"
                        | "year"
                        | "duration"
                        | "creators"
                        | "starring"
                        | "paid"
                        | "playback"
                        | "addedAt"
                )
            });
            items.push(film);
        }
        if page["nextOffset"].is_null() {
            if items.is_empty() {
                return Err("empty catalog".into());
            }
            items.sort_by(|a, b| b["addedAt"].as_str().cmp(&a["addedAt"].as_str()));
            return Ok(serde_json::to_string(&items)?);
        }
        offset = page["nextOffset"]
            .as_u64()
            .filter(|n| *n > offset)
            .ok_or("invalid offset")?;
    }
    Err("too many pages".into())
}

pub fn saved(dir: &Path) -> Result<String> {
    let file = dir.join("catalog-v1.json");
    if let Ok(bytes) = fs::read(&file) {
        if let Ok(Value::Array(items)) = serde_json::from_slice(&bytes) {
            if !items.is_empty()
                && items
                    .iter()
                    .all(|i| i["title"].is_string() && i["available"] != false)
            {
                return Ok(serde_json::to_string(&items)?);
            }
        }
    }
    let seed = include_bytes!(concat!(env!("OUT_DIR"), "/seed.gz"));
    collect(|_| {
        let mut raw = String::new();
        GzDecoder::new(&seed[..]).read_to_string(&mut raw)?;
        Ok(raw)
    })
}

pub fn series(slug: &str) -> Result<Value> {
    if slug.is_empty()
        || slug.len() > 200
        || !slug
            .bytes()
            .all(|c| c.is_ascii_alphanumeric() || c == b'-' || c == b'_')
    {
        return Err("invalid series".into());
    }
    let body = crate::api::Api::new()
        .agent
        .get(format!(
            "https://www.jumpflix.tv/api/mobile/v1/series/{slug}"
        ))
        .call()?
        .body_mut()
        .with_config()
        .limit(LIMIT)
        .read_to_string()?;
    let item: Value = serde_json::from_str(&body)?;
    if item["slug"] != slug || item["available"] == false || !item["seasons"].is_array() {
        return Err("unavailable".into());
    }
    Ok(item)
}

pub fn refresh(dir: &Path) -> Result<String> {
    let agent: ureq::Agent = ureq::Agent::config_builder()
        .timeout_global(Some(Duration::from_secs(12)))
        .tls_config(
            TlsConfig::builder()
                .provider(TlsProvider::NativeTls)
                .root_certs(RootCerts::PlatformVerifier)
                .build(),
        )
        .build()
        .into();
    let body = collect(|offset| {
        let url =
            format!("https://www.jumpflix.tv/api/mobile/v1/catalog?offset={offset}&limit=200");
        Ok(agent
            .get(url)
            .header("Accept", "application/json")
            .call()?
            .body_mut()
            .with_config()
            .limit(LIMIT)
            .read_to_string()?)
    })?;
    // Only replace the last complete snapshot after validating all pages.
    let tmp = dir.join(format!("catalog-{}.tmp", std::process::id()));
    if fs::write(&tmp, &body).is_ok() && fs::rename(&tmp, dir.join("catalog-v1.json")).is_err() {
        let _ = fs::remove_file(tmp);
    }
    Ok(body)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn bundled_catalog_works_offline() {
        let data = saved(Path::new("target/nonexistent")).unwrap();
        let items: Vec<Value> = serde_json::from_str(&data).unwrap();
        assert!(items.len() > 100);
        assert!(items
            .iter()
            .all(|i| i["available"] != false && i["id"].is_string()));
    }
    #[test]
    fn pagination_deduplicates_and_hides_unavailable_titles() {
        let data = collect(|offset| Ok(if offset == 0 {
            r#"{"schemaVersion":1,"items":[{"id":"a","title":"A"},{"id":"x","available":false}],"nextOffset":2}"#
        } else {
            assert_eq!(offset,2);
            r#"{"schemaVersion":1,"items":[{"id":"a","title":"A"},{"id":"b","title":"B"}]}"#
        }.into())).unwrap();
        let values: Vec<Value> = serde_json::from_str(&data).unwrap();
        assert_eq!(values.len(), 2);
        assert_eq!(values[1]["title"], "B");
    }
    #[test]
    fn reject_broken_pages() {
        for page in [
            r#"{"schemaVersion":2,"items":[]}"#,
            r#"{"schemaVersion":1,"items":[],"nextOffset":0}"#,
            "{}",
        ] {
            assert!(collect(|_| Ok(page.into())).is_err());
        }
    }
}
