// SPDX-License-Identifier: GPL-3.0-only
use crate::{account::Account, api::Api, catalog, oauth};
use serde_json::{json, Value};
use std::sync::{
    atomic::{AtomicBool, Ordering},
    mpsc, Arc,
};
use std::{path::PathBuf, time::Instant};
use tao::{
    dpi::LogicalSize,
    event::{Event, WindowEvent},
    event_loop::{ControlFlow, EventLoopBuilder},
    window::{Fullscreen, Icon, Theme, WindowBuilder},
};
use wry::{http::Response, WebContext, WebViewBuilder};

const MASCOT: &[u8] = include_bytes!("../../app/src/main/res/drawable-nodpi/mascot_icon.png");
const HOME: &str = "jumpflix://localhost/";

fn icon() -> Option<Icon> {
    let mut reader = png::Decoder::new(MASCOT).read_info().ok()?;
    let mut data = vec![0; reader.output_buffer_size()];
    let info = reader.next_frame(&mut data).ok()?;
    Icon::from_rgba(data, info.width, info.height).ok()
}

fn local(url: &str) -> bool {
    matches!(
        url,
        "jumpflix://localhost"
            | "https://jumpflix.localhost"
            | "http://jumpflix.localhost"
            | "jumpflix://localhost/"
            | "https://jumpflix.localhost/"
            | "http://jumpflix.localhost/"
    )
}

fn title_url(path: &str) -> Option<String> {
    let (kind, slug) = path.split_once('/')?;
    if !matches!(kind, "movie" | "series")
        || slug.is_empty()
        || slug.len() > 200
        || !slug
            .bytes()
            .all(|c| c.is_ascii_alphanumeric() || matches!(c, b'-' | b'_'))
    {
        return None;
    }
    Some(format!("https://www.jumpflix.tv/{kind}/{slug}"))
}

fn open_title(path: &str) {
    if let Some(url) = title_url(path) {
        external(url);
    }
}

pub fn external(url: String) {
    #[cfg(windows)]
    let cmd = "explorer.exe";
    #[cfg(target_os = "macos")]
    let cmd = "open";
    #[cfg(target_os = "linux")]
    let cmd = "xdg-open";
    std::thread::spawn(move || {
        let _ = std::process::Command::new(cmd).arg(url).status();
    });
}

enum Message {
    Ready,
    Reply(Value),
    Flushed,
    Data(String, bool),
    Fullscreen,
    ExitFull,
    Probe(String),
}

pub fn launch(dir: PathBuf, probe: bool, start: Instant) -> Result<(), Box<dyn std::error::Error>> {
    let event_loop = EventLoopBuilder::<Message>::with_user_event().build();
    let window = WindowBuilder::new()
        .with_title("JUMPFLIX Rust")
        .with_window_icon(icon())
        .with_theme(Some(Theme::Dark))
        .with_background_color((16, 15, 15, 255))
        .with_inner_size(LogicalSize::new(1200., 750.))
        .with_min_inner_size(LogicalSize::new(760., 500.))
        .build(&event_loop)?;
    let proxy = event_loop.create_proxy();
    let key = oauth::random();
    let ipc_key = key.clone();
    let (tx, rx) = mpsc::channel::<Option<Value>>();
    let cancelled = Arc::new(AtomicBool::new(false));
    let cancel = cancelled.clone();
    let notify = proxy.clone();
    let stop = cancelled.clone();
    std::thread::spawn(move || {
        let api = Api::new();
        let mut account = Account::default();
        for cmd in rx {
            let Some(cmd) = cmd else {
                let _ = account.flush(&api);
                break;
            };
            let reply = account.handle(&api, cmd, &stop);
            if notify.send_event(Message::Reply(reply)).is_err() {
                break;
            }
        }
        let _ = notify.send_event(Message::Flushed);
    });
    let requests = tx.clone();
    let mut context = WebContext::new(Some(dir.join("webview")));
    let builder = WebViewBuilder::new_with_web_context(&mut context)
        .with_background_color((16,15,15,255))
        .with_custom_protocol("jumpflix".into(), move |_,req| {
            if req.uri().path()=="/hls.js" {
                use std::io::Read;
                let mut script=Vec::new();
                let _=flate2::read::GzDecoder::new(&include_bytes!(concat!(env!("OUT_DIR"),"/hls.gz"))[..]).read_to_end(&mut script);
                return Response::builder().header("Content-Type","text/javascript").body(script.into()).unwrap();
            }
            let (kind, content): (&str,&[u8]) = match req.uri().path() {
                "/" => ("text/html; charset=utf-8",include_bytes!("index.html")),
                "/account.js" => ("text/javascript; charset=utf-8",include_bytes!("account.js")),
                "/community.js" => ("text/javascript; charset=utf-8",include_bytes!("community.js")),
                "/discovery.js" => ("text/javascript; charset=utf-8",include_bytes!("discovery.js")),
                "/controls.js" => ("text/javascript; charset=utf-8",include_bytes!("controls.js")),
                "/player.js" => ("text/javascript; charset=utf-8",include_bytes!("player.js")),
                "/kernel.svg" => ("image/svg+xml",include_bytes!("kernel.svg")),
                "/app.js" => ("text/javascript; charset=utf-8",include_bytes!("app.js")),
                "/style.css" => ("text/css",include_bytes!("style.css")),
                "/popcorn.png" => ("image/png",MASCOT),
                "/brand.ttf" => ("font/ttf",include_bytes!("../../app/src/main/res/font/bebas_neue.ttf")),
                "/font-license" => ("text/plain",include_bytes!("../../app/src/main/assets/licenses/BebasNeue-OFL.txt")),
                _ => return Response::builder().status(404).body(Vec::new().into()).unwrap(),
            };
            Response::builder().header("Content-Type",kind)
                .header("Content-Security-Policy","default-src 'self'; connect-src 'self' https:; media-src https: blob:; img-src 'self' https:; frame-src https://www.youtube.com https://player.vimeo.com; object-src 'none'; base-uri 'none'; form-action 'none'")
                .body(content.into()).unwrap()
        })
        .with_navigation_handler(|url| local(&url))
        .with_new_window_req_handler(|_,_| wry::NewWindowResponse::Deny)
        .with_ipc_handler(move |req| {
            if !local(&req.uri().to_string()) { return; }
            // Some system WebViews report the top URL for iframe IPC. Only the local
            // main document receives the per-window capability via evaluate_script.
            if let Some(raw)=req.body().strip_prefix("account:") {
                if raw.len()>32768{return;}
                let Ok(mut cmd)=serde_json::from_str::<Value>(raw) else {return;};
                if cmd["key"]!=ipc_key{return;}
                cmd["key"]=Value::Null;
                match cmd["op"].as_str() {
                    Some("cancel")=>cancel.store(true,Ordering::Release),
                    Some("music"|"reviews"|"spots")=>{
                        let sender=proxy.clone();
                        std::thread::spawn(move || {
                            let reply=crate::discovery::reply(&Api::new(),&cmd);
                            let _=sender.send_event(Message::Reply(reply));
                        });
                    }
                    Some("series")=>{
                        let sender=proxy.clone();
                        std::thread::spawn(move || {
                            let slug=cmd["slug"].as_str().unwrap_or("");
                            let episodes=catalog::series(slug).ok();
                            let _=sender.send_event(Message::Reply(json!({"op":"series","slug":slug,"series":episodes})));
                        });
                    }
                    Some("google"|"link")=>{cancel.store(false,Ordering::Release);let _=requests.send(Some(cmd));}
                    _=>{let _=requests.send(Some(cmd));}
                }
                return;
            }
            let msg = match req.body().as_str() {
                "ready" => Message::Ready,
                "fullscreen" => Message::Fullscreen,
                "exitfull" => Message::ExitFull,
                s if s.starts_with("title:") => return open_title(&s[6..]),
                s if probe && s.starts_with("probe:") => Message::Probe(s.to_owned()),
                _ => return,
            };
            let _ = proxy.send_event(msg);
        }).with_url(HOME);
    #[cfg(windows)]
    let builder = {
        use wry::WebViewBuilderExtWindows;
        builder.with_https_scheme(true)
    };
    #[cfg(any(windows, target_os = "macos"))]
    let web = builder.build(&window)?;
    #[cfg(target_os = "linux")]
    let web = {
        use tao::platform::unix::WindowExtUnix;
        use wry::WebViewBuilderExtUnix;
        builder.build_gtk(window.default_vbox().unwrap())?
    };

    let worker = event_loop.create_proxy();
    let mut launched = false;
    let mut closing = false;
    event_loop.run(move |event, _, control| {
        *control = ControlFlow::Wait;
        match event {
            Event::WindowEvent {
                event: WindowEvent::CloseRequested,
                ..
            } if !closing => {
                closing = true;
                cancelled.store(true, Ordering::Release);
                window.set_visible(false);
                let _ = tx.send(None);
                let timeout = worker.clone();
                std::thread::spawn(move || {
                    std::thread::sleep(std::time::Duration::from_secs(5));
                    let _ = timeout.send_event(Message::Flushed);
                });
            }
            Event::UserEvent(Message::Flushed) if closing => *control = ControlFlow::Exit,
            Event::UserEvent(Message::Reply(reply)) if !closing => {
                let _ = web.evaluate_script(&format!("onAccount({reply})"));
            }
            Event::UserEvent(Message::Fullscreen) => {
                let mode = window
                    .fullscreen()
                    .is_none()
                    .then_some(Fullscreen::Borderless(None));
                let enabled = mode.is_some();
                window.set_fullscreen(mode);
                let _ = web.evaluate_script(&format!("setFullscreen({enabled})"));
            }
            Event::UserEvent(Message::ExitFull) => {
                window.set_fullscreen(None);
                let _ = web.evaluate_script("setFullscreen(false)");
            }
            Event::UserEvent(Message::Ready) => {
                let _ = web.evaluate_script(&format!("connectAccount('{key}',{probe})"));
                if !launched {
                    let info = worker.clone();
                    std::thread::spawn(move || {
                        let supported = oauth::available(&Api::new());
                        let _ = info
                            .send_event(Message::Reply(json!({"op":"support","google":supported})));
                    });
                }
                launched = true;
                let sender = worker.clone();
                let cache = dir.clone();
                std::thread::spawn(move || {
                    if let Ok(saved) = catalog::saved(&cache) {
                        let _ = sender.send_event(Message::Data(saved, false));
                    }
                    match catalog::refresh(&cache) {
                        Ok(data) => {
                            let _ = sender.send_event(Message::Data(data, true));
                        }
                        Err(e) if probe => {
                            let _ =
                                sender.send_event(Message::Probe(format!("catalog error: {e}")));
                        }
                        _ => (),
                    }
                });
            }
            Event::UserEvent(Message::Data(data, live)) => {
                let _ = web.evaluate_script(&format!("receive({data},{live},{probe})"));
            }
            Event::UserEvent(Message::Probe(info)) => {
                let line = format!("{}ms {info}\n", start.elapsed().as_millis());
                use std::io::Write;
                if let Ok(mut log) = std::fs::OpenOptions::new()
                    .create(true)
                    .append(true)
                    .open(dir.join("probe.log"))
                {
                    let _ = log.write_all(line.as_bytes());
                }
            }
            _ => {}
        }
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn only_allow_jumpflix_titles() {
        assert_eq!(
            title_url("series/a-2").unwrap(),
            "https://www.jumpflix.tv/series/a-2"
        );
        for bad in [
            "movie/../x",
            "https://other.invalid",
            "series/",
            "movie/a?b",
            "movie/test&abc",
        ] {
            assert!(title_url(bad).is_none());
        }
        assert!(!local("https://jumpflix.localhost.example/"));
        assert!(!local("https://www.youtube.com"));
    }
}
