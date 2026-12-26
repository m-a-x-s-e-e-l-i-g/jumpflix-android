# JUMPFLIX Rust desktop preview

Unzip the entire Windows x64 archive and start **jumpflix.exe**. Keep
**WebView2Loader.dll** next to it. This preview uses the installed Microsoft
Edge WebView2 Runtime. It ships without a JVM or a bundled browser engine.

Browse the guest catalog, search films and people, and keep a local list.
Use the arrow keys and Enter, Escape to go back, and F11 for fullscreen.
YouTube and Vimeo films use official embedded players. Other sources, paid
titles and series open their JUMPFLIX title page in the default browser.
Provider restrictions can still prevent playback.

Rust handles the native window, catalog API, validation and cache. Wry hosts
the local HTML/CSS/JavaScript interface in the system WebView. The saved
catalog and WebView profile live under the user's cache directory in
`jumpflix-rust`. The list belongs to that profile and can be lost when
clearing the cache. This build has no account sign-in, progress sync, XPOP,
reviews, native HLS player or episode controls. Keep the Compose app for these.

## Development

From this directory on Windows with Rust x86_64-pc-windows-gnu and MinGW,
run `./package.ps1`. It builds the release executable and stages the x64
loader from the locked webview2-com-sys crate. The ZIP is written to
`../build/rust-preview`. Linux and macOS builds are unverified.

- `cargo test --release --locked` covers catalog validation and navigation rules.
- Optional UI smoke test with Playwright and Chromium available to Node:
  `node test-ui.cjs`. Set CHROMIUM to override the test browser executable.
  This checks player frame creation without streaming a film.
- After packaging, close other Jumpflix windows and use
  `./measure.ps1 -Client Rust -Runs 3` or `./measure.ps1 -Client Compose -Runs 3`
  with a locally built Compose distribution. WindowMs measures the first
  responding titled window, which can precede drawing any content. The
  Rust --probe flag records the first render after catalog delivery in
  `probe.log` in the cache directory. It does not wait for poster downloads.
  Memory samples include child processes eight seconds after the window
  appears. Summed working sets may count shared pages multiple times.

## Credits

JUMPFLIX client source is licensed under GPL-3.0-only. See LICENSE.
Bebas Neue is distributed under the SIL Open Font License (BebasNeue-OFL.txt).
Microsoft WebView2Loader.dll is supplied with the WebView2 SDK by Microsoft.
Branding, artwork and film rights remain with their respective owners.
