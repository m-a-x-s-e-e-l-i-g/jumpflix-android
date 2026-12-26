// SPDX-License-Identifier: GPL-3.0-only
use crate::api::{Api, Result, Session, SERVICE};
use base64::{engine::general_purpose::URL_SAFE_NO_PAD, Engine};
use serde_json::{json, Value};
use sha2::{Digest, Sha256};
use std::{
    io::{Read, Write},
    net::TcpListener,
    sync::atomic::{AtomicBool, Ordering},
    time::{Duration, Instant},
};
use url::Url;

const CALLBACK: &str = "https://www.jumpflix.tv/auth/desktop";
const CANCELLED: &str = "Google sign-in cancelled or timed out.";
pub fn available(api: &Api) -> bool {
    api.agent.head(CALLBACK).call().is_ok_and(|r| {
        r.status().is_success()
            && r.headers()
                .get("X-Jumpflix-Desktop")
                .is_some_and(|v| v == "pkce-v1")
    })
}
pub fn random() -> String {
    let mut bytes = [0u8; 32];
    getrandom::fill(&mut bytes).expect("system random source");
    URL_SAFE_NO_PAD.encode(bytes)
}

fn callback<'a>(request: &'a str, host: &str, path: &str) -> Option<&'a str> {
    let mut lines = request.split("\r\n");
    let query = lines
        .next()?
        .strip_prefix(&format!("GET {path}?"))?
        .strip_suffix(" HTTP/1.1")?;
    let hosts: Vec<_> = lines
        .filter_map(|l| l.split_once(':'))
        .filter(|(k, _)| k.eq_ignore_ascii_case("host"))
        .map(|(_, v)| v.trim())
        .collect();
    if hosts != [host] {
        return None;
    }
    if query == "error=cancelled" {
        return Some("");
    }
    let code = query.strip_prefix("code=")?;
    (!code.is_empty()
        && code.len() <= 2048
        && code
            .bytes()
            .all(|c| c.is_ascii_alphanumeric() || b"._~-".contains(&c)))
    .then_some(code)
}

pub fn google(api: &Api, user: Option<&Session>, cancel: &AtomicBool) -> Result<Session> {
    if !available(api) {
        return Err("Google sign-in is unavailable on desktop.");
    }
    let listener = TcpListener::bind("127.0.0.1:0").map_err(|_| SERVICE)?;
    listener.set_nonblocking(true).map_err(|_| SERVICE)?;
    let address = listener.local_addr().map_err(|_| SERVICE)?;
    let nonce: String = random()
        .bytes()
        .take(16)
        .map(|c| format!("{c:02x}"))
        .collect();
    let path = format!("/jumpflix/{nonce}");
    let redirect = format!("{CALLBACK}?port={}&nonce={nonce}", address.port());
    let verifier = random();
    let challenge = URL_SAFE_NO_PAD.encode(Sha256::digest(verifier.as_bytes()));
    let mut url = Url::parse(&format!("{}/auth/v1/authorize", api.origin)).map_err(|_| SERVICE)?;
    url.query_pairs_mut()
        .append_pair("provider", "google")
        .append_pair("redirect_to", &redirect)
        .append_pair("code_challenge", &challenge)
        .append_pair("code_challenge_method", "s256");
    if let Some(session) = user {
        url.query_pairs_mut()
            .append_pair("skip_http_redirect", "true");
        let data = api.request(
            Some(session),
            "GET",
            &format!(
                "/auth/v1/user/identities/authorize?{}",
                url.query().ok_or(SERVICE)?
            ),
            Value::Null,
            "",
        )?;
        url = Url::parse(data["url"].as_str().ok_or(SERVICE)?).map_err(|_| SERVICE)?;
        if url.scheme() != "https"
            || url.host_str() != Some("accounts.google.com")
            || !url.username().is_empty()
            || url.password().is_some()
        {
            return Err(SERVICE);
        }
    }
    if cancel.load(Ordering::Acquire) {
        return Err(CANCELLED);
    }
    crate::window::external(url.to_string());
    let now = Instant::now();
    while now.elapsed() < Duration::from_secs(300) && !cancel.load(Ordering::Acquire) {
        let Ok((mut stream, _)) = listener.accept() else {
            std::thread::sleep(Duration::from_millis(100));
            continue;
        };
        stream
            .set_read_timeout(Some(Duration::from_secs(1)))
            .map_err(|_| SERVICE)?;
        let mut bytes = [0; 8192];
        let mut n = 0;
        while n < bytes.len() && !bytes[..n].windows(4).any(|p| p == b"\r\n\r\n") {
            match stream.read(&mut bytes[n..]) {
                Ok(0) | Err(_) => break,
                Ok(count) => n += count,
            }
        }
        let Some((headers, _)) = std::str::from_utf8(&bytes[..n])
            .ok()
            .and_then(|v| v.split_once("\r\n\r\n"))
        else {
            continue;
        };
        let Some(code) = callback(headers, &address.to_string(), &path) else {
            continue;
        };
        let _=stream.write_all(b"HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\nReturn to JUMPFLIX. You can close this tab.");
        drop(stream);
        if code.is_empty() || cancel.load(Ordering::Acquire) {
            return Err(CANCELLED);
        }
        let new = api.login("pkce", json!({"auth_code":code,"code_verifier":verifier}))?;
        if user.is_some_and(|u| u.owner != new.owner) {
            return Err("Google returned a different account.");
        }
        return Ok(new);
    }
    Err(CANCELLED)
}

#[test]
fn validate_browser_return() {
    let valid = "GET /jumpflix/abc?code=ok HTTP/1.1\r\nHost: 127.0.0.1:43210";
    assert_eq!(
        callback(valid, "127.0.0.1:43210", "/jumpflix/abc"),
        Some("ok")
    );
    assert_eq!(callback(valid, "localhost", "/jumpflix/abc"), None);
    assert_eq!(callback(valid, "127.0.0.1:43210", "/jumpflix/other"), None);
}
