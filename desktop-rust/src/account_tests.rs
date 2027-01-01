// SPDX-License-Identifier: GPL-3.0-only
// Real HTTP transport, isolated loopback fixture. No external accounts or keys.
use crate::{account::Account, api::Api};
use serde_json::{json, Value};
use std::{
    io::{BufRead, BufReader, Read, Write},
    net::TcpListener,
    sync::{atomic::AtomicBool, Arc, Mutex},
};

#[derive(Default)]
struct Fixture {
    writes: Vec<(String, Value, String)>,
    public: bool,
    completed: bool,
    renewed: bool,
    offline: bool,
}

fn server() -> (Api, Arc<Mutex<Fixture>>) {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let mut api = Api::new();
    api.origin = format!("http://{}", listener.local_addr().unwrap());
    api.site = api.origin.clone();
    api.key = "fixture".into();
    let state = Arc::new(Mutex::new(Fixture::default()));
    let record = Arc::downgrade(&state);
    listener.set_nonblocking(true).unwrap();
    std::thread::spawn(move || {
        while record.strong_count() > 0 {
            let Ok((mut stream, _)) = listener.accept() else {
                std::thread::sleep(std::time::Duration::from_millis(2));
                continue;
            };
            // Accepted sockets can inherit non-blocking mode on Windows.
            stream.set_nonblocking(false).unwrap();
            stream
                .set_read_timeout(Some(std::time::Duration::from_secs(5)))
                .unwrap();
            let mut reader = BufReader::new(&stream);
            let mut first = String::new();
            reader.read_line(&mut first).unwrap();
            let mut headers = String::new();
            loop {
                let mut line = String::new();
                if reader.read_line(&mut line).unwrap() == 0 || line == "\r\n" {
                    break;
                }
                headers.push_str(&line.to_lowercase());
            }
            let n = headers
                .lines()
                .find_map(|s| s.strip_prefix("content-length: "))
                .unwrap_or("0")
                .trim()
                .parse()
                .unwrap();
            let mut buffer = vec![0; n];
            reader.read_exact(&mut buffer).unwrap();
            let body: Value = serde_json::from_slice(&buffer).unwrap_or_default();
            let handle = record.upgrade().unwrap();
            let mut f = handle.lock().unwrap();
            let path = first.split_whitespace().nth(1).unwrap();
            let table = path.split('?').next().unwrap();
            if !first.starts_with("GET") {
                f.writes
                    .push((first.clone(), body.clone(), headers.clone()));
            }
            if matches!(
                table,
                "/rest/v1/video_songs" | "/rest/v1/reviews_with_author"
            ) {
                assert!(!headers.contains("authorization:"));
            } else if table.starts_with("/rest/") {
                assert!(headers.contains("authorization: bearer test-token"));
            }
            if f.offline {
                write!(
                    stream,
                    "HTTP/1.1 503 Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                )
                .unwrap();
                continue;
            }
            let result = match table {
                "/api/mobile/v1/community" => {
                    assert!(!headers.contains("apikey:"));
                    if path.ends_with("?id=me") || first.starts_with("POST") {
                        assert!(headers.contains("authorization: bearer test-token"));
                        json!({"id":"fixture","lists":[]})
                    } else {
                        assert!(!headers.contains("authorization:"));
                        json!({"leaders":[]})
                    }
                }
                "/rest/v1/video_songs" => {
                    json!([{"id":1,"video_id":9,"song":{"title":"Night","artist":"Alex"},"start_offset_seconds":34}])
                }
                "/rest/v1/reviews_with_author" => {
                    json!([{"id":5,"media_id":9,"author_name":"Sam@example.test","body":"Great!"},{"id":6,"media_id":7,"body":"Other"}])
                }
                "/auth/v1/token" => {
                    f.renewed = path.contains("refresh_token");
                    json!({"user":{"id":"fixture","email":"a@example.test","identities":[{"provider":"google"}]},
                        "access_token":"test-token","refresh_token":if f.renewed{"rotated"}else{"test-refresh"},"expires_in":if f.renewed{3600}else{10}})
                }
                "/rest/v1/rpc/user_stats_overview" => {
                    json!({"found":true,"watched_items":if f.completed{2}else{1},"ratings_count":2,"reviews_count":1})
                }
                "/rest/v1/content_suggestions" => {
                    json!([{"status":"approved","xp_units":2},{"status":"pending","xp_units":9}])
                }
                "/rest/v1/profile_lists" => json!([{"is_public":f.public}]),
                "/rest/v1/profile_list_items" if first.starts_with("GET") => {
                    json!([{"media":{"type":"movie"},"media_id":9}])
                }
                "/rest/v1/watch_history" if first.starts_with("POST") => {
                    if body["is_watched"] == true {
                        f.completed = true;
                    }
                    Value::Null
                }
                "/rest/v1/watch_history" if path.contains("duration_seconds") => {
                    json!([{"media_id":"movie:9:yt:abc","is_watched":false,"position_seconds":22,"duration_seconds":100}])
                }
                _ => json!([]),
            };
            let out = result.to_string();
            write!(stream,"HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{out}",out.len()).unwrap();
        }
    });
    (api, state)
}

#[test]
fn account_round_trip() {
    let (api, fixture) = server();
    let mut client = Account::default();
    let cancel = AtomicBool::new(false);
    let mut call = |c| client.handle(&api, c, &cancel);
    let response =
        call(json!({"op":"login","email":"a@example.test","password":"fixture-password"}));
    assert_eq!(response["error"], Value::Null, "{response}");
    assert!(!["test-token", "test-refresh", "fixture-password"]
        .iter()
        .any(|s| response.to_string().contains(s)));
    let acc = &response["account"];
    assert_eq!(acc["stats"]["points"], 80);
    assert_eq!(acc["profile"]["google"], true);
    assert_eq!(acc["history"]["movie:9"]["position"], 22);
    assert_eq!(acc["saved"][0], "movie:9");
    let other = call(json!({"op":"save","owner":"other","id":"movie:9","add":false}));
    assert!(other["error"].is_string());
    let saved = call(json!({"op":"save","owner":"fixture","id":"movie:8","add":true}));
    assert_eq!(saved["account"]["saved"][0], "movie:8");
    assert!(fixture.lock().unwrap().renewed);
    let rated = call(json!({"op":"rating","owner":"fixture","id":"movie:9","value":8}));
    assert_eq!(rated["account"]["ratings"]["9"], 8);
    let review = call(json!({"op":"review","owner":"fixture","id":"movie:9","value":" Great! "}));
    assert_eq!(review["account"]["reviews"]["9"], "Great!");
    for position in [33, 85, 90] {
        let reply = call(
            json!({"op":"progress","owner":"fixture","media":"movie:9:yt:abc","position":position,"duration":100}),
        );
        assert_eq!(reply["error"], Value::Null, "{reply}");
        assert_eq!(
            reply["account"]["history"]["movie:9"]["seen"],
            position >= 85
        );
        if position >= 85 {
            assert_eq!(reply["account"]["stats"]["points"], 85);
        }
    }
    let logout = call(json!({"op":"logout","owner":"fixture"}));
    assert!(logout["account"].is_null());
    let stale = call(json!({"op":"watched","owner":"fixture","media":"movie:1"}));
    assert!(stale["account"].is_null() && stale["error"].is_string());
    let f = fixture.lock().unwrap();
    assert!(f.writes.iter().any(|(q, _, _)| q.starts_with("PATCH ")
        && q.contains("is_watched=eq.false")
        && q.contains("watched_at=lt.")));
    assert!(f
        .writes
        .iter()
        .any(|(q, b, h)| q.starts_with("POST /rest/v1/watch_history")
            && b["is_watched"] == false
            && h.contains("ignore-duplicates")));
    assert_eq!(
        f.writes
            .iter()
            .filter(|(_, b, _)| b["is_watched"] == true)
            .count(),
        1
    );
    assert!(f.writes.last().unwrap().0.contains("logout?scope=local"));
}

#[test]
fn never_write_to_public_list() {
    let (api, state) = server();
    state.lock().unwrap().public = true;
    let mut client = Account::default();
    let cancel = AtomicBool::new(false);
    let response = client.handle(
        &api,
        json!({"op":"login","email":"guest@example.test","password":"example"}),
        &cancel,
    );
    assert!(response["error"].as_str().unwrap().contains("private"));
    assert!(response["account"]["saved"].is_null());
    let reply = client.handle(
        &api,
        json!({"op":"save","owner":"fixture","id":"movie:3","add":true}),
        &cancel,
    );
    assert!(reply["error"].is_string());
    assert!(!state
        .lock()
        .unwrap()
        .writes
        .iter()
        .any(|(q, _, _)| q.contains("profile_list_items")));
}

#[test]
fn remember_rotate_restart_and_sign_out() {
    let (api, fixture) = server();
    let mut client = Account::default();
    let cancel = AtomicBool::new(false);
    let response = client.handle(&api,json!({"op":"login","email":"a@example.test","password":"fixture-password","remember":true}),&cancel);
    assert_eq!(response["remember"], true);
    assert_eq!(client.vault.read().unwrap().unwrap().1, "test-refresh");
    client.handle(&api, json!({"op":"refresh","owner":"fixture"}), &cancel);
    assert_eq!(client.vault.read().unwrap().unwrap().1, "rotated");
    let mut restarted = Account::default();
    restarted.vault = client.vault;
    fixture.lock().unwrap().offline = true;
    let failed = restarted.handle(&api, json!({"op":"resumeSession"}), &cancel);
    assert!(failed["account"].is_null());
    assert_eq!(failed["error"], crate::api::SERVICE);
    assert_eq!(restarted.vault.read().unwrap().unwrap().1, "rotated");
    fixture.lock().unwrap().offline = false;
    let reply = restarted.handle(&api, json!({"op":"resumeSession"}), &cancel);
    assert_eq!(reply["account"]["profile"]["id"], "fixture");
    assert_eq!(reply["account"]["stats"]["points"], 80);
    assert!(!reply.to_string().contains("rotated"));
    assert!(fixture
        .lock()
        .unwrap()
        .writes
        .iter()
        .any(|(_, b, _)| b["refresh_token"] == "rotated"));
    restarted.handle(&api, json!({"op":"logout","owner":"fixture"}), &cancel);
    assert!(restarted.vault.read().unwrap().is_none());
    assert!(restarted.handle(&api, json!({"op":"resumeSession"}), &cancel)["account"].is_null());
}

#[test]
fn reject_mismatched_restore_and_allow_session_only() {
    let (api, _fixture) = server();
    let mut client = Account::default();
    let cancel = AtomicBool::new(false);
    client.vault.save("other", "test-refresh").unwrap();
    let reply = client.handle(&api, json!({"op":"resumeSession"}), &cancel);
    assert!(reply["account"].is_null());
    assert_eq!(reply["error"], crate::api::EXPIRED);
    assert!(client.vault.read().unwrap().is_none());
    let reply = client.handle(
        &api,
        json!({"op":"login","email":"a@example.test","password":"fixture-password"}),
        &cancel,
    );
    assert_eq!(reply["remember"], false);
    assert!(client.vault.read().unwrap().is_none());
}

#[test]
fn public_credits_and_reviews_do_not_use_a_session() {
    let (api, _fixture) = server();
    let songs = crate::discovery::reply(&api, &json!({"op":"music"}));
    assert_eq!(songs["data"]["movie:9"][0]["title"], "Night");
    let reviews = crate::discovery::reply(&api, &json!({"op":"reviews","id":"movie:9"}));
    assert_eq!(reviews["data"]["entries"][0]["author"], "Sam");
    assert_eq!(reviews["data"]["entries"].as_array().unwrap().len(), 1);
    let invalid = crate::discovery::reply(&api, &json!({"op":"reviews","id":"movie:9&extra"}));
    assert!(invalid["data"].is_null());
}

#[test]
fn retry_progress_after_an_offline_token_refresh() {
    let (api, fixture) = server();
    let mut client = Account::default();
    let cancel = AtomicBool::new(false);
    client.handle(
        &api,
        json!({"op":"login","email":"a@example.test","password":"fixture-password"}),
        &cancel,
    );
    fixture.lock().unwrap().offline = true;
    let reply = client.handle(&api,json!({"op":"progress","owner":"fixture","media":"movie:9:yt:abc","position":55,"duration":100}),&cancel);
    assert_eq!(reply["pending"], true);
    fixture.lock().unwrap().offline = false;
    let reply = client.handle(
        &api,
        json!({"op":"retryProgress","owner":"fixture"}),
        &cancel,
    );
    assert_eq!(reply["pending"], false);
    assert_eq!(reply["account"]["history"]["movie:9"]["position"], 55);
}

#[test]
fn community_keeps_owner_and_public_access_separate() {
    let (api, fixture) = server();
    let mut account = Account::default();
    let cancel = AtomicBool::new(false);
    let mut call = |c| account.handle(&api, c, &cancel);
    assert!(call(json!({"op":"community","target":"me"}))["expired"] == true);
    call(json!({"op":"login","email":"a@example.test","password":"fixture-password"}));
    let public = call(json!({"op":"community","target":"","request":1}));
    assert!(public["data"]["leaders"].is_array());
    assert!(public.get("account").is_none());
    for (owner, target) in [("other", "me"), ("fixture", ""), ("fixture", "?id=me")] {
        assert!(call(
            json!({"op":"community","target":target,"owner":owner,"change":{"action":"delete"}})
        )["error"]
            .is_string());
    }
    let edited = call(
        json!({"op":"community","target":"me","owner":"fixture","change":{"action":"create","title":"Trips"}}),
    );
    assert_eq!(edited["data"]["id"], "fixture");
    assert_eq!(
        fixture
            .lock()
            .unwrap()
            .writes
            .iter()
            .filter(|(p, _, _)| p.contains("/community"))
            .count(),
        1
    );
}
