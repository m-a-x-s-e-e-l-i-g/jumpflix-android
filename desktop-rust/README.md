# JUMPFLIX Rust desktop preview 5

One Rust client serves Windows, Linux and macOS. Rust owns authentication,
the catalog, history and account sync. The UI uses local HTML, CSS and JS
through Wry and the system WebView. No JVM or browser engine is bundled.

- Windows x64 — extract the whole ZIP and start jumpflix.exe. Keep
  WebView2Loader.dll beside it. Requires Microsoft Edge WebView2 Runtime.
- Linux x86_64 — extract the tarball and run ./Jumpflix/jumpflix. Requires
  WebKitGTK 4.1, GTK 3, D-Bus and OpenSSL 3. For Ubuntu, install
  libwebkit2gtk-4.1-0 and xdg-utils if needed.
- macOS — the macOS build job produces a universal Jumpflix.app for Intel
  and Apple Silicon. Local preview builds are ad hoc signed and not notarized.

[Desktop privacy policy](https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/blob/main/docs/DESKTOP-PRIVACY.md)
· [Code signing policy](https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/blob/main/docs/SIGNING.md)

To uninstall, sign out and delete the extracted Windows folder or remove
the Store app from Windows Settings. The portable client keeps its guest
data and cache in `%LOCALAPPDATA%\jumpflix-rust`.

## Account and viewing

Use Account to sign in with your JUMPFLIX email and password. Google sign-in
and linking appear when the website advertises its desktop PKCE callback.
Check **Keep me signed in on this computer** before signing in to store the
refresh token and account ID in Windows Credential Manager, macOS Keychain
or a Linux Secret Service keyring. Passwords and access tokens are never saved.
Leave this unchecked on a shared device. If the keyring is unavailable, you
can still use the app for this session. Restoring a saved session requires
internet access. Use **Retry saved sign-in** after a connection failure.
Sign out removes the saved sign-in and requests local session revocation.
The guest list stays separate in the WebView profile. Clearing the app cache
also clears that guest list. Account data stays with your JUMPFLIX account.

Shuffle Explore, search by title, song, artist or person, and choose a name
to browse their work as filmmaker or athlete. Open Reviews on a film or series
without signing in. Use Spots & songs on a movie or Spots during an episode
to jump to a timestamp. Account → Autoplay next episode remembers your choice
on this device (Off, 5s, 8s or 15s). Escape cancels the countdown.

Choose an episode, sync your private
list, rate titles, publish or update public reviews, and check your stats.
The player reports progress from 10 seconds and marks a title watched at
85 percent. Failed progress updates retry after 30 seconds or via Sync account while
the app stays open. Unsynced progress is discarded on exit. XPOP comes from server activity. The app gives 5 points per
watched item, 15 per rating, 25 per review and 10 per approved contribution
unit. Editing an existing rating or review adds no extra points.

YouTube and Vimeo use provider frames. HLS and direct sources play in the
local video element where supported. Other sources and paid films open the
JUMPFLIX title page in the browser. The app cannot monitor external playback.
The JUMPFLIX player has a timeline, mute, pause, ten-second jumps and
fullscreen. Controls fade after two seconds of playback. Move to the top or
bottom edge to bring them back over embedded video. Space or K toggles
playback, J and L skip ten seconds, M toggles sound and F toggles fullscreen.
Escape dismisses the active panel or countdown, leaves fullscreen and then
closes playback. F11 works throughout the app. Provider restrictions and
system WebView support can affect playback and controls.

## Profiles, lists and community stats

Open **Account → Community stats** to see daily activity, the most watched
titles and the XPOP leaderboard. Select a contributor to see their public
profile and lists. Sign in and open **Account → Profile & lists** to edit
your public bio, Instagram handle and YouTube channel. New lists start
private. Use **Lists** on a film or series to add or remove it. The bookmark
still uses the separate private **My list**. Profile and list changes need
an internet connection and are shared with jumpflix.tv.

## Development

Run `cargo test --locked --release` for the local account API fixtures and
catalog checks. No test credentials or production writes are needed.
On Windows x64 with Rust GNU and MinGW run `./package.ps1`. On Linux install
libwebkit2gtk-4.1-dev, libgtk-3-dev, libssl-dev, libdbus-1-dev, pkg-config and a C compiler.
On macOS install Xcode command line tools and both Rust apple-darwin targets.
Run `bash package.sh` on Linux or macOS. Artifacts go to `../build/rust-preview5`.
The GitHub workflow builds all three OS targets from desktop-rust.

- Optional UI smoke test with Playwright and Chromium available to Node:
  `node test-ui.cjs`. Set CHROMIUM to override the test browser executable.
  This checks navigation, credits, review pages, guest isolation, playback
  events and autoplay without streaming a film. Set TEST_VIDEO to the path
  of a seekable WebM test clip of at least 30 seconds for the local playback test.
- To test the actual OS keychain with a disposable test entry, run
  `cargo test --locked --release system_keychain_round_trip -- --ignored`.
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
