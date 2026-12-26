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
}

fn server() -> (Api, Arc<Mutex<Fixture>>) {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let mut api = Api::new();
    api.origin = format!("http://{}", listener.local_addr().unwrap());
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
            if table.starts_with("/rest/") {
                assert!(headers.contains("authorization: bearer test-token"));
            }
            let result = match table {
                "/auth/v1/token" => {
                    f.renewed = path.contains("refresh_token");
                    json!({"user":{"id":"fixture","email":"a@example.test","identities":[{"provider":"google"}]},
                        "access_token":"test-token","refresh_token":"test-refresh","expires_in":if f.renewed{3600}else{10}})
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
