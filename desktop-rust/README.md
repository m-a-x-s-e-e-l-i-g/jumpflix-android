# JUMPFLIX Rust desktop preview 2

One Rust client serves Windows, Linux and macOS. Rust owns authentication,
the catalog, history and account sync. The UI uses local HTML, CSS and JS
through Wry and the system WebView. No JVM or browser engine is bundled.

- Windows x64 — extract the whole ZIP and start jumpflix.exe. Keep
  WebView2Loader.dll beside it. Requires Microsoft Edge WebView2 Runtime.
- Linux x86_64 — extract the tarball and run ./Jumpflix/jumpflix. Built on
  Ubuntu 24.04 with WebKitGTK 4.1, GTK 3 and OpenSSL 3. For Ubuntu, install
  libwebkit2gtk-4.1-0 and xdg-utils if needed.
- macOS — the macOS build job produces a universal Jumpflix.app for Intel
  and Apple Silicon. Local preview builds are ad hoc signed and not notarized.

## Account and viewing

Use Account to sign in with your JUMPFLIX email and password. Google sign-in
and linking appear when the website advertises its desktop PKCE callback.
The app keeps credentials and session tokens out of its cache. Sessions live
in memory until the app closes. Sign out revokes only the desktop session.
The guest list stays separate in the WebView profile. Clearing the app cache
also clears that guest list. Account data stays with your JUMPFLIX account.

Browse films, search titles and people, choose an episode, sync your private
list, rate titles, publish or update public reviews, and check your stats.
The player reports progress from 10 seconds and marks a title watched at
85 percent. Failed progress updates can be retried with Sync account during
this session. XPOP comes from server activity. The app gives 5 points per
watched item, 15 per rating, 25 per review and 10 per approved contribution
unit. Editing an existing rating or review adds no extra points.

YouTube and Vimeo use provider frames. HLS and direct sources play in the
local video element where supported. Other sources and paid films open the
JUMPFLIX title page in the browser. The app cannot monitor external playback.
Use arrow keys and Enter, Escape to go back, and F11 for fullscreen.

## Development

Run `cargo test --locked --release` for the local account API fixtures and
catalog checks. No test credentials or production writes are needed.
On Windows x64 with Rust GNU and MinGW run `./package.ps1`. On Linux install
libwebkit2gtk-4.1-dev, libgtk-3-dev, libssl-dev, pkg-config and a C compiler.
On macOS install Xcode command line tools and both Rust apple-darwin targets.
Run `bash package.sh` on Linux or macOS. Artifacts go to `../build/rust-accounts`.
The GitHub workflow builds all three OS targets from desktop-rust.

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

HLS playback uses the light distribution of hls.js 1.7.4 from the same
dependency as Compose Desktop. The unmodified browser script is under
vendor and is compressed at build time. See hls-LICENSE.txt for notices.
