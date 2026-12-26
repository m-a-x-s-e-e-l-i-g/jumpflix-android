// SPDX-License-Identifier: GPL-3.0-only
#![cfg_attr(all(windows, not(debug_assertions)), windows_subsystem = "windows")]
mod account;
#[cfg(test)]
mod account_tests;
mod api;
mod catalog;
mod discovery;
mod history;
mod oauth;
mod vault;
mod window;

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let start = std::time::Instant::now();
    let dir = dirs::cache_dir()
        .ok_or("no user cache directory")?
        .join("jumpflix-rust");
    std::fs::create_dir_all(&dir)?;
    window::launch(dir, std::env::args().any(|a| a == "--probe"), start)
}
