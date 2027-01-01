<p align="center">
  <img src="app/src/main/res/drawable-nodpi/mascot.png" height="110" alt="JUMPFLIX popcorn character">
</p>

<h1 align="center">JUMPFLIX Apps</h1>

<p align="center">Parkour cinema for the big screen. Android TV, Android phones and a compact Rust app for Windows, Linux and macOS.</p>

<p align="center">
  <a href="https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/actions/workflows/android.yml"><img src="https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/actions/workflows/android.yml/badge.svg" alt="Android build"></a>
  <a href="https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/actions/workflows/rust-desktop.yml"><img src="https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/actions/workflows/rust-desktop.yml/badge.svg" alt="Rust desktop build"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 8.0 or newer">
  <a href="https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/releases"><img src="https://img.shields.io/badge/status-alpha-E63B28" alt="Alpha"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-blue" alt="GPL-3.0-only"></a>
</p>

<p align="center">
  <a href="https://www.jumpflix.tv">Website</a> ·
  <a href="https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/releases/tag/v0.1.0-alpha36">Download Alpha 36</a> ·
  <a href="https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/issues">Report an issue</a>
</p>

## Alpha 36 · Rust desktop

The [small desktop client](desktop-rust/README.md) shares one codebase across
Windows, Linux and macOS. Preview 5 includes player controls, optional persistent sign-in, XPOP,
public and private lists, viewing history, public reviews, filmmaker and athlete profiles,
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

## What it does

- Browse parkour films, documentaries, and series with portrait posters and daily featured picks.
- Continue watching, save your list, and see which films you've already watched.
- Search by film, filmmaker, athlete, song, or soundtrack artist.
- Explore creator and athlete profiles, video spots, and credited songs.
- Sign in with your existing JUMPFLIX account or Google for XPOP, stats, ratings, and reviews.
- Watch with JUMPFLIX player controls that fade away when idle, using touch or a TV remote.

One APK supports both phone and TV layouts. Android TV remains the main target.
Built with Kotlin, Compose Multiplatform, and Android Media3.

## A look inside

<table>
  <tr><th>Phone</th><th>Android TV</th></tr>
  <tr>
    <td align="center"><img src="docs/screenshots/phone.png" width="235" alt="JUMPFLIX phone Home with featured artwork and film browsing rows"></td>
    <td align="center"><img src="docs/screenshots/tv.png" width="560" alt="JUMPFLIX Android TV Home with remote navigation and film browsing rows"></td>
  </tr>
</table>

## Install

**[Alpha 36](https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/releases/tag/v0.1.0-alpha36)**

Android phones and Android TV share one APK. The compact Rust desktop client
uses your operating system’s web engine. Extract the entire desktop archive
to a new folder. You can keep an earlier desktop preview in its own folder.

| Platform | Download |
| --- | --- |
| Android phone and Android TV · Android 8.0+ | [APK](https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/releases/download/v0.1.0-alpha36/jumpflix-android.apk) |
| Windows · x64 | [Portable ZIP](https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/releases/download/v0.1.0-alpha36/jumpflix-windows-x64.zip) |
| Linux desktop · x86-64 | [tar.gz](https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/releases/download/v0.1.0-alpha36/jumpflix-linux-x64.tar.gz) |
| macOS · Apple Silicon and Intel | [Universal ZIP](https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/releases/download/v0.1.0-alpha36/jumpflix-macos-universal.zip) |

[Installation guide](https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/releases/download/v0.1.0-alpha36/INSTALL.md) · [SHA-256 checksums](https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/releases/download/v0.1.0-alpha36/SHA256SUMS.txt)

**Android and Android TV** — Open the APK on your device or install it over
ADB with `adb install -r jumpflix-android.apk`. The release APK uses the same
debug signing certificate as Alpha 27, so you can update in place. A separate
CI or development APK may have a different signature.

For TV sign-in, choose **Account → Sign in with QR code**. Scan the code on
your own TV, match the code on your phone, continue with Google, then approve
on the phone and confirm the email on the TV. Codes expire in five minutes.
You can also use email and password.

**Windows** — Extract the ZIP and open `jumpflix.exe`. Keep `WebView2Loader.dll`
beside it. Microsoft Edge WebView2 Runtime is required. Windows may show
a warning because the executable is unsigned.

**Linux** — Extract the archive and run `./Jumpflix/jumpflix` in a graphical
desktop session. Install WebKitGTK 4.1, GTK 3, OpenSSL 3 and D-Bus. On
Ubuntu, install `libwebkit2gtk-4.1-0`, `xdg-utils` and `gstreamer1.0-libav`
for common codecs. A Secret Service keyring is needed to remember sign-in.

**macOS** — Extract the ZIP and open `Jumpflix.app` or move it to Applications.
The app has an ad hoc signature and lacks Apple notarization. macOS may
block it. See [Apple’s guide to opening downloaded apps](https://support.apple.com/en-gb/102445).

## Code signing policy

Every release download has a matching Sigstore signature. See the
[verification guide](docs/SIGNING.md) for Cosign commands, Android certificate
fingerprints and upgrade compatibility. We are preparing SignPath Foundation
signing for future Windows downloads. See the [Windows release guide](docs/WINDOWS.md)
and [desktop privacy policy](docs/DESKTOP-PRIVACY.md).

## Playback and account notes

- Android uses Media3 for direct/HLS streams. The Android app also plays YouTube and Vimeo
  inside the TV app using the same official embeds as phones. Choose **Provider**
  if your TV lacks WebView support or a provider restricts playback.
- Sign in with the same account on your phone, TV and desktop.
  Bookmark a title to create a private **My list** on your website profile.
  Use **Continue watching** to resume films and episodes on another device.
- Open a series and use **Resume** or **Next episode**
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

For the released Rust client, see the [desktop build instructions](desktop-rust/README.md#development).

### Optional Compose desktop preview

Run the Compose preview with JDK 17:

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
