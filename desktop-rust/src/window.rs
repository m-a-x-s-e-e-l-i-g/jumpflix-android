// SPDX-License-Identifier: GPL-3.0-only
use crate::catalog;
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
}

enum Message {
    Ready,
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
    let mut context = WebContext::new(Some(dir.join("webview")));
    let builder = WebViewBuilder::new_with_web_context(&mut context)
        .with_background_color((16,15,15,255))
        .with_custom_protocol("jumpflix".into(), move |_,req| {
            let (kind, content): (&str,&[u8]) = match req.uri().path() {
                "/" => ("text/html; charset=utf-8",include_bytes!("index.html")),
                "/app.js" => ("text/javascript; charset=utf-8",include_bytes!("app.js")),
                "/style.css" => ("text/css",include_bytes!("style.css")),
                "/popcorn.png" => ("image/png",MASCOT),
                "/brand.ttf" => ("font/ttf",include_bytes!("../../app/src/main/res/font/bebas_neue.ttf")),
                "/font-license" => ("text/plain",include_bytes!("../../app/src/main/assets/licenses/BebasNeue-OFL.txt")),
                _ => return Response::builder().status(404).body(Vec::new().into()).unwrap(),
            };
            Response::builder().header("Content-Type",kind)
                .header("Content-Security-Policy","default-src 'self'; img-src 'self' https:; frame-src https://www.youtube.com https://player.vimeo.com; object-src 'none'; base-uri 'none'; form-action 'none'")
                .body(content.into()).unwrap()
        })
        .with_navigation_handler(|url| local(&url))
        .with_new_window_req_handler(|_,_| wry::NewWindowResponse::Deny)
        .with_ipc_handler(move |req| {
            if !local(&req.uri().to_string()) { return; }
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
    event_loop.run(move |event, _, control| {
        *control = ControlFlow::Wait;
        match event {
            Event::WindowEvent {
                event: WindowEvent::CloseRequested,
                ..
            } => *control = ControlFlow::Exit,
            Event::UserEvent(Message::Fullscreen) => {
                let mode = window
                    .fullscreen()
                    .is_none()
                    .then_some(Fullscreen::Borderless(None));
                window.set_fullscreen(mode);
            }
            Event::UserEvent(Message::ExitFull) => window.set_fullscreen(None),
            Event::UserEvent(Message::Ready) if !launched => {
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
