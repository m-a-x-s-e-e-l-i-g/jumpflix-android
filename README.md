<p align="center">
  <img src="app/src/main/res/drawable-nodpi/mascot.png" height="110" alt="JUMPFLIX popcorn character">
</p>

<h1 align="center">JUMPFLIX Apps</h1>

<p align="center">Parkour cinema for the big screen. Android TV first, Android phones, and desktop previews in Rust and Compose Multiplatform.</p>

<p align="center">
  <a href="https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/actions/workflows/android.yml"><img src="https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/actions/workflows/android.yml/badge.svg" alt="Android build"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 8.0 or newer">
  <a href="https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/releases"><img src="https://img.shields.io/badge/status-alpha-E63B28" alt="Alpha"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-blue" alt="GPL-3.0-only"></a>
</p>

<p align="center">
  <a href="https://www.jumpflix.tv">Website</a> ·
  <a href="https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/releases">Download alpha</a> ·
  <a href="https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/issues">Report an issue</a>
</p>

## Rust desktop preview

The [small desktop client](desktop-rust/README.md) shares one codebase across
Windows, Linux and macOS. Preview 5 includes player controls, optional persistent sign-in, XPOP,
private lists, viewing history, public reviews, filmmaker and athlete profiles,
song search, timestamped credits, Explore shuffle and episode autoplay.
See the client README for platform requirements and current limitations.

## Profiles, lists and community stats

Open **Account → Community stats** to see daily activity, the most watched
titles and the XPOP leaderboard. Select a contributor to see their public
profile and lists. Sign in and open **Account → Profile & lists** to edit
your public bio, Instagram handle and YouTube channel. New lists start
private. Use **Lists** on a film or series to add or remove it. The bookmark
still uses the separate private **My list**. Profile and list changes need
an internet connection and are shared with jumpflix.tv.

## Android TV sign-in

Alpha 35 adds **Account → Sign in with QR code**. Scan with a phone camera,
check the matching code and continue with Google. Approve on the phone and
confirm your email address on the TV with the remote. Codes expire after
five minutes. The browser flow needs the matching `/auth/tv` route on
www.jumpflix.tv. Email and password sign-in are still available on TV.

## What it does

- Browse parkour films, documentaries, and series with portrait posters and daily featured picks.
- Continue watching, save your list, and see which films you've already watched.
- Search by film, filmmaker, athlete, song, or soundtrack artist.
- Explore creator and athlete profiles, video spots, and credited songs.
- Sign in with your existing JUMPFLIX account or Google for XPOP, stats, ratings, and reviews.
- Watch with JUMPFLIX player controls that fade away when idle, using touch or a TV remote.

One APK supports both phone and TV layouts. Android TV remains the main target.
Built with Kotlin, Compose Multiplatform, and Android Media3.

The Compose desktop preview targets **Windows, Linux and macOS**, with fullscreen browsing,
arrow-key navigation, portrait posters, search and film/episode details. Current
desktop source opens the JUMPFLIX website player inside the app, with a local player
as a fallback. Desktop sign-in lasts for the current app session and includes
XPOP totals, My list, Continue watching and watched badges. Daily picks skip watched films.
Google sign-in appears when the website supports desktop callbacks.

The Alpha 31 desktop source adds song and soundtrack artist search. Choose
**People** in Search or select a creator or athlete on a title to explore their
filmography. Open **Reviews** to read public reviews as a guest. Sign in and
choose **Rate & review** to give a score out of 10 or post and edit a public review.

In the Alpha 32 desktop source, open **Spots & songs** during a film or **Spots**
during an episode. Choose a timestamp to jump there, or press Escape to close
the panel. Under **Account → Your stats**, explore your viewing progress, ratings,
reviews and contributions. Android TV now focuses the active season when you
select **Episodes**.

In the Alpha 34 source, open **Settings → Autoplay next episode** to choose
**Off**, **5s**, **8s** (default) or **15s**. Each device remembers its own choice,
including when signed out. The timer starts only after the episode finishes
and a playable successor is available. Choose **Play now** to skip the wait
or **Cancel** to stay here. Back on Android and Escape on desktop also cancel
the countdown. At the end of the series playback stops.

On Android TV, open a poster on Home and press Back from the details to
return to that poster, even after shuffling Explore.

During fullscreen playback on desktop, move the pointer to the top edge or
press an arrow key to reveal the toolbar. Escape leaves fullscreen before
closing playback. F11 toggles fullscreen.

## A look inside

<table>
  <tr><th>Phone</th><th>Android TV</th></tr>
  <tr>
    <td align="center"><img src="docs/screenshots/phone.png" width="235" alt="JUMPFLIX phone Home with featured artwork and film browsing rows"></td>
    <td align="center"><img src="docs/screenshots/tv.png" width="560" alt="JUMPFLIX Android TV Home with remote navigation and film browsing rows"></td>
  </tr>
</table>

## Install

**[0.1.0-alpha27 — first multiplatform alpha](https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/releases/tag/v0.1.0-alpha27)**

| Platform | Download |
| --- | --- |
| Android phone / Android TV, Android 8.0+ | [APK](https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/releases/download/v0.1.0-alpha27/jumpflix-android.apk) |
| Windows, x86-64 | [Portable ZIP](https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/releases/download/v0.1.0-alpha27/jumpflix-windows-x64.zip) |
| Linux desktop, x86-64 | [tar.gz](https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/releases/download/v0.1.0-alpha27/jumpflix-linux-x64.tar.gz) |
| macOS, Apple Silicon (M-series) | [tar.gz](https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/releases/download/v0.1.0-alpha27/jumpflix-macos-arm64.tar.gz) |

Desktop downloads include their Java runtime. Extract the **entire** archive;
keep the runtime and app folders with the launcher. These are portable apps,
not system installers. Intel Mac and ARM Linux/Windows binaries are not included.

**Windows:** extract the ZIP, open `Jumpflix`, then run `Jumpflix.exe`.

**Linux:** extract the archive, then run `./Jumpflix/bin/Jumpflix` from the extracted
directory. A graphical desktop is required; no administrator install is needed.

**macOS:** extract the archive and open `Jumpflix.app` (or move it to Applications).
This alpha has no Developer ID signature or Apple notarization; see
[Apple's guidance for opening downloaded apps](https://support.apple.com/en-gb/102445).
Windows may also show an unsigned-app warning.

**Android / Android TV:**

1. Download **jumpflix-android.apk** from [Releases](https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/releases).
2. Open the APK on your Android phone and allow installation from that source when Android asks.
3. Open JUMPFLIX. Browse as a guest, or sign in with your existing account.

For Android TV or a phone connected over ADB:

```sh
adb install -r jumpflix-android.apk
```

**Android 8.0+ required.** This is an alpha distributed as a debug-signed APK.
It uses the same signing identity as the earlier Android alpha, so it can update
that installation without clearing its local data. CI debug APKs can use a
different signing identity; use the release APK for consistent updates.
Phone playback has been tested on a Nothing A063 running Android 15. Android TV
has been tested in an emulator; physical TV testing is still needed.

The downloadable alpha27 desktop builds open playback in your browser. Windows
has been manually checked. Linux and macOS have passed build and automated UI
checks in CI, with manual hardware testing pending.
Checksums and a standalone installation guide are included with the release.

## Playback and account notes

- Android uses Media3 for direct/HLS streams. Alpha 28 also plays YouTube and Vimeo
  inside the TV app using the same official embeds as phones. Choose **Provider**
  if your TV lacks WebView support or a provider restricts playback.
- Sign in with the same account on your phone, TV and desktop.
  Bookmark a title to create a private **My list** on your website profile.
  Use **Continue watching** to resume films and episodes on another device.
- In the Alpha 30 source, open a series and use **Resume** or **Next episode**
  to play the suggested season and episode. You can still pick any available
  episode yourself. Signed-in desktop viewers can mark films and individual
  episodes watched using the check mark.
- Older Android saves and guest activity remain available when signed out.
  They are never uploaded automatically to a shared TV account.
- A saved catalog keeps browsing available when refresh fails. Streaming needs internet.
- All platforms refresh from the live JUMPFLIX catalog. A bundled copy is used
  on first launch if the API is unreachable.
- Compose desktop sign-in lasts until you close the app. Rust can remember your login. Keep the computer online to sync.
  Playback in an external browser or provider app cannot report back to JUMPFLIX.
- Casting, offline video downloads and iOS are not included yet.

## Build it yourself

Install **JDK 17** and the **Android SDK 35** with **Build Tools 35.0.0**.
Set `JAVA_HOME` and `ANDROID_HOME`, then run:

```sh
./gradlew :app:assembleDebug
```

On Windows, use `gradlew.bat` instead of `./gradlew`.
The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

Run the local checks:

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug
./gradlew :shared:desktopTest :desktop:test
node --test scripts/test-player-bridge.mjs
```

Run the desktop TV preview with JDK 17:

```sh
./gradlew :desktop:run
```

In-app playback uses the system web engine. Windows needs the Microsoft Edge
WebView2 Runtime. macOS includes WKWebView. On Debian/Ubuntu, install
`libwebkit2gtk-4.1-0` and `gstreamer1.0-libav` for WebKitGTK and common video
codecs. If a provider restricts embedding, use the player's **Open in browser**
button.

Use arrow keys to move, Enter to select, Esc to go back, and F11 for fullscreen.
The desktop preview also supports mouse input and remotes that send keyboard keys.
Build a self-contained app with `./gradlew :desktop:createDistributable` on the
target OS. Installers use `:desktop:packageMsi`, `:desktop:packageDeb` or
`:desktop:packageDmg`; signing and platform packaging tools require local setup.
Desktop builds currently also need the Android SDK because the project includes
the Android app and shared Android target.

More detail: [development guide](docs/DEVELOPMENT.md) · [test and device validation](VALIDATION.md).

## Credits and license

The interface takes inspiration from [NuvioTV](https://github.com/NuvioMedia/NuvioTV),
with attributed reuse of its TV focus-card component. See [THIRD_PARTY.md](THIRD_PARTY.md)
for source provenance and third-party licenses.

App source is licensed under [GPL-3.0-only](LICENSE). JUMPFLIX branding, catalog artwork,
and videos remain their respective owners' material; the code license does not grant media rights.
The website lives in the separate [jumpflix.tv repository](https://github.com/m-a-x-s-e-e-l-i-g/jumpflix.tv).
