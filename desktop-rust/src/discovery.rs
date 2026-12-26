// SPDX-License-Identifier: GPL-3.0-only
// Only public credits and reviews. The account worker and its bearer token stay separate.
use crate::{
    api::{Api, Result, SERVICE},
    history::{canonical, media_number},
};
use serde_json::{json, Value};

fn tracks(api: &Api) -> Result<Value> {
    let mut index = json!({});
    let mut after = 0;
    for _ in 0..100 {
        let path = format!("/rest/v1/video_songs?select=id,video_id,start_offset_seconds,song:songs!video_songs_song_id_fkey(title,artist)&order=id.asc&id=gt.{after}&limit=500");
        let page = api.request(None, "GET", &path, Value::Null, "")?;
        let rows = page.as_array().ok_or(SERVICE)?;
        for row in rows {
            let Some(id) = row["video_id"].as_u64().filter(|n| *n > 0) else {
                continue;
            };
            let song = &row["song"];
            let Some(title) = song["title"].as_str().filter(|s| !s.trim().is_empty()) else {
                continue;
            };
            let key = format!("movie:{id}");
            if index[&key].is_null() {
                index[&key] = json!([]);
            }
            index[&key].as_array_mut().ok_or(SERVICE)?.push(json!({
                "title":title,"artist":song["artist"].as_str().unwrap_or(""),
                "start":row["start_offset_seconds"].as_f64().filter(|v| *v>=0.)
            }));
        }
        if rows.len() < 500 {
            return Ok(index);
        }
        after = rows
            .last()
            .and_then(|r| r["id"].as_u64())
            .filter(|n| *n > after)
            .ok_or(SERVICE)?;
    }
    Err(SERVICE)
}

fn reviews(api: &Api, id: &str, offset: u64) -> Result<Value> {
    let n = media_number(id)?;
    let path=format!("/rest/v1/reviews_with_author?select=id,media_id,author_name,body,updated_at&media_id=eq.{n}&order=updated_at.desc,id.desc&limit=11&offset={offset}");
    let page = api.request(None, "GET", &path, Value::Null, "")?;
    let rows = page.as_array().ok_or(SERVICE)?;
    let entries: Vec<_> = rows
        .iter()
        .take(10)
        .filter(|r| r["media_id"] == n)
        .filter_map(|row| {
            let body = row["body"].as_str()?.trim();
            if body.is_empty() {
                return None;
            }
            let name = row["author_name"]
                .as_str()
                .unwrap_or("")
                .split('@')
                .next()?
                .trim();
            Some(json!({
                "id":row["id"],
                "author": if name.is_empty() { "Anonymous" } else { name },
                "body":body,
                "date":row["updated_at"]
            }))
        })
        .collect();
    Ok(json!({"entries":entries,"more":rows.len()>10}))
}

fn spots(api: &Api, id: &str) -> Result<Value> {
    let key = canonical(id)?;
    let (base, ep) = key
        .split_once(":ep:")
        .map_or((key.as_str(), None), |(base, ep)| (base, Some(ep)));
    let n = media_number(base)?;
    let mut url =
        url::Url::parse("https://www.jumpflix.tv/api/spot-chapters").map_err(|_| SERVICE)?;
    let kind = if ep.is_some() { "series" } else { "movie" };
    if !base.starts_with(kind) {
        return Err(SERVICE);
    }
    url.query_pairs_mut()
        .append_pair("mediaId", &n.to_string())
        .append_pair("mediaType", kind);
    if ep.is_some() {
        url.query_pairs_mut().append_pair("playbackKey", &key);
    }
    let mut response = api.agent.get(url.as_str()).call().map_err(|_| SERVICE)?;
    if !response.status().is_success() {
        return Err(SERVICE);
    }
    let bytes = response
        .body_mut()
        .with_config()
        .limit(2_097_152)
        .read_to_vec()
        .map_err(|_| SERVICE)?;
    let data: Value = serde_json::from_slice(&bytes).map_err(|_| SERVICE)?;
    chapters(&data, if ep.is_some() { &key } else { "" })
}

fn chapters(data: &Value, key: &str) -> Result<Value> {
    let entries: Vec<_> = data["chapters"]
        .as_array()
        .ok_or(SERVICE)?
        .iter()
        .filter_map(|c| {
            if c["playbackKey"].as_str().unwrap_or("") != key {
                return None;
            }
            let start = c["startSeconds"].as_f64()?;
            if start < 0. || c["endSeconds"].as_f64()? <= start {
                return None;
            }
            Some(
                json!({"title":c["spot"]["name"].as_str().unwrap_or("Parkour spot"),"start":start}),
            )
        })
        .collect();
    Ok(json!(entries))
}

pub fn reply(api: &Api, cmd: &Value) -> Value {
    let id = cmd["id"].as_str().unwrap_or("");
    let offset = cmd["offset"].as_u64().unwrap_or(0);
    let result = match cmd["op"].as_str() {
        Some("reviews") => reviews(api, id, offset),
        Some("music") => tracks(api),
        Some("spots") => spots(api, id),
        _ => Err(SERVICE),
    };
    json!({"op":cmd["op"],"id":id,"offset":offset,"data":result.ok()})
}

#[test]
fn spots_only_match_the_current_episode() {
    let data = json!({"chapters":[
      {"playbackKey":"series:4:ep:a","startSeconds":5,"endSeconds":10,"spot":{"name":"A"}},
      {"playbackKey":"series:4:ep:b","startSeconds":2,"endSeconds":3},
      {"startSeconds":2,"endSeconds":1}
    ]});
    assert_eq!(
        chapters(&data, "series:4:ep:a").unwrap(),
        json!([{"title":"A","start":5.0}])
    );
    assert_eq!(chapters(&data, "").unwrap(), json!([]));
}
