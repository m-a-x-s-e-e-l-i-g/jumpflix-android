# Development and implementation notes

See the [README](../README.md) for installation and a quick overview.

A TV-first Kotlin/Compose Multiplatform client for the JUMPFLIX parkour film archive.
Android TV / Google TV is the primary target; one APK also supports phone touch input.
Windows, Linux and macOS share a desktop JVM target. iOS and tvOS are out of scope.

## Project structure

- `app`: the existing Android phone/TV app, including Media3/provider playback,
  Android account flows, Keystore session storage, XPOP and device-local library.
- `shared/src/commonMain`: Compose branding, poster content, palette and typography.
  Android retains its native TV focus-card container around the shared poster.
- `shared/src/jvmMain`: catalog models, search normalization, daily featured picks,
  progress model, account and XPOP clients, and paginated catalog download/cache validation. Android and
  desktop compile the same source directory against their own JVM APIs. Java APIs
  are intentional: all currently selected platforms support JVM bytecode.
- `desktop`: a Compose desktop TV preview with real catalog browsing, cached/seed
  fallback, search, details, playable seasons/episodes, visible keyboard focus and
  fullscreen. SwingWebView opens the player-only JUMPFLIX website route for the
  film or episode. That route renders the website's VideoPlayer component.
  If the website player does not start, the desktop app serves its own official
  provider embeds and bundled hls.js over loopback, then closes the server on Back.
  Paid titles and external sources use browser handoff. Desktop sign-in reads
  watched titles and XPOP. The session is kept in memory until exit or sign-out.
  The player sends time and duration only. The desktop app owns identity,
  media selection, resume state and authenticated history writes.
  The Google option requires a successful HEAD request to the website's
  `/auth/desktop` endpoint. The browser sends the one-time code to the local
  callback, which closes on return, cancellation or timeout. The PKCE verifier
  stays in the app.

Keep shared code in this repository instead of copying it into one repo per OS.
Move additional UI and logic when a platform needs it; playback, input integration
and secure storage remain platform-specific. Desktop reuses the original Android
brand/font/license assets and public account configuration through its resource
source set. The public repository URL stays unchanged.

Run `./gradlew :desktop:run`; use arrows/Enter, Escape and F11. Remotes must send
keyboard events; HDMI-CEC and arbitrary remote protocols are not integrated.
`:desktop:createDistributable` bundles the required Java runtime. The GitHub Actions
matrix builds desktop app images on Windows, Linux and macOS; a native package must
be built on its matching OS. macOS uses package version `1.0.0` internally because
the DMG packager requires a positive major version; this remains a desktop preview.

The migration pins Compose Multiplatform 1.8.2 to the existing Kotlin 2.1.20 /
Compose 1.8 Android toolchain. It does not upgrade the entire build to a newer
framework generation at the same time as extracting shared code.

## Android behavior

TV starts with focus on the active menu entry. Returning from a Home poster
restores the original shelf and film by ID when still available. Home also
preserves the Explore shuffle and scroll positions on Android phones. Returning
from the hero or another destination focuses the menu. Remote regression tests
inject native D-pad and keyboard events without assigning focus through test
semantics. The TV menu owns the popcorn character; Home/Settings keep the wordmark
without repeating the character. Phone branding is unchanged.

For keyboard control in the emulator, enable hardware keyboard input in the AVD
(`hw.keyboard=yes`) and give the emulator window keyboard focus. The on-screen
remote is available under **More → Directional Pad**.

The current UI uses a compact branded phone masthead, portrait browse cards,
wide featured artwork, and shared primary/secondary controls. The 48dp phone header
uses the compact wordmark and XPOP icon/number; profiles replace it with a fixed
Back bar. Landscape phones
use a side rail; TV keeps labeled remote navigation. Account and stats refresh
with a pull gesture, TV Up at the top, or an accessibility action.

The visual reference is [Nuvio](https://github.com/NuvioMedia/NuvioTV): cinematic
artwork, a large featured film, horizontal browsing rows, dark surfaces, and clear
remote focus. This is a focused JUMPFLIX client with selected upstream reuse.

Search prepares normalized film and song text during background data loading,
normalizes each query once, and reuses canonical people keys. Only the visible
search mode is matched; typing updates Search without rebuilding the app shell.
Home reuses its sorted/grouped rows, and local library/history reads run off the
UI thread. These optimizations apply automatically, without a separate device mode.

Home features six random eligible films per local calendar day, stable throughout
that day. Signed-in featured picks exclude completed account watches across video
providers, including completions waiting to sync. Features wait for the account's
history to load; if no unseen eligible films remain, the featured area is omitted.
Home rows, Search, My list, and profile filmographies show a checkmark and Watched
badge on completed titles. Watched posters suppress stale resume bars and expose
the same status to screen readers. Films count as watched across video providers;
series require an explicit whole-series watch, not just one completed episode.
The feed starts with Continue watching (when present), New,
then Explore. Explore's Randomize button reshuffles its titles and
returns that row to its beginning. Saved catalogs remain usable without an offline
banner on Home; catalog refresh/status stays available in Settings.

Unavailable titles stay out of Home, Search, My list, and people filmographies.
Episodes without a playback source and empty seasons are hidden, preserving the
original episode numbers. Saved IDs and resume history remain intact, so titles
can return when the catalog marks them available again. Paid titles remain visible.

## First alpha

- Home, discovery rows, title/creator/athlete/song/artist search, and film/series details.
- 2:3 portrait posters throughout home rows, search, and My list on phone and TV.
- Account bookmarks and resume progress, including separate episode keys.
- An icon bookmark adds/removes titles from My list. Unwatched partial plays show
  **Resume**; completed account watches show **Rewatch** and start from the beginning,
  even when an old device-local resume position exists.
- Native filmmaker/creator and athlete profiles, opened from film credits or
  **Search → People**, with role filters, filmographies, and existing Instagram links.
- Approved spot chapters and credited songs on film details, with per-episode spots
  for series. Timestamp actions start playback at a cue; links open parkour.spot
  and Spotify. The custom player follows the current spot/song and has a credits list.
- Media3 playback for authorized direct/HLS streams.
- Custom JUMPFLIX controls: play/pause, timeline, ±10 seconds, speed, mute, and
  phone fullscreen. Controls fade over 100 ms after two seconds of playback inactivity and
  return on touch or remote input. Media remote buttons also work natively.
- Back and playback controls respect the camera cutout and gesture areas. Mute and
  fullscreen use labeled icons; landscape retains a Back icon in the control row.
- Official YouTube and Vimeo embeds on phones and TVs with working WebView support.
  The Provider button opens the original video with a timestamp when available.
  Playback in another app cannot report progress back to JUMPFLIX.
- TV launcher support and remote-friendly buttons and cards.
- The original JUMPFLIX popcorn character, mascot launcher icon, and Bebas Neue wordmark.
- Email/password sign-in to the existing JUMPFLIX account service, encrypted session
  persistence with Android Keystore, refresh on restore, and device-local sign-out.
- Google sign-in through the system browser, with a one-time PKCE return to the app.
- Shared account XPOP total and breakdown, with the website's popcorn mark and reward notice.
- Automatic watched rewards at 85% playback, manual movie/episode watched actions,
  and signed-in ratings and public reviews using the existing website account rows.
- A dated real catalog snapshot for browsing when refresh is unavailable.
- No private API tokens, service-role keys, or user sessions are bundled.

Maps, casting, notifications,
offline video downloads, and iOS/tvOS builds are outside this first alpha.

## Accounts

Use the **Account** tab to sign in with the same email and password as jumpflix.tv.
The bundled `auth-config.json` contains only the website's public Supabase URL and
public anonymous/publishable key. It contains no service-role key or user session.
Passwords go directly to that HTTPS Auth service and are never persisted. Session
tokens are encrypted with an Android Keystore AES-GCM key, and backups/transfers
of app data are disabled. Sign-out uses `scope=local` so website sessions stay intact.

Choose **Continue with Google** for the same Google account you use on the website.
The app opens the system browser, keeps the private PKCE verifier encrypted on the
device, and exchanges the returned one-time code directly with Supabase. It never
receives your Google password. Pending sign-ins expire after ten minutes and are
consumed once. The exact Supabase redirect entry is:

```text
tv.jumpflix.android://auth/callback
```

This entry was added to the existing project's auth redirect allowlist on
2026-11-01; the website URL and Google provider configuration were preserved.
For another Supabase deployment, add that exact URI to Auth → URL Configuration.
Completed watches, ratings, reviews, and XPOP use the same account data as the
website.

## Account library in Alpha 29

- Signed-in bookmarks use a private profile list with an ID derived from the user
  ID. No list is created until the first save. Existing lists with the same name
  are left alone. If the owner makes this list public, set it back to private on
  the website to resume app updates.
- Android keeps guest and pre-29 library records in the original preferences.
  Each account has a separate cache and offline queue. Failed changes retry on
  the next foreground refresh. The app does not import another viewer's activity.
- Android and desktop read active watch history, map movie provider IDs and
  episode keys, and update unfinished positions after ten seconds. Updates
  require an older timestamp and an unfinished row. Inserts ignore conflicts.
  Completion still uses the existing 85% threshold.
- Desktop retries pending progress during the session, including on player exit.
  Unsynced positions can be lost when closing offline. The website player needs
  the matching desktop callback changes. The local player also reports time for
  direct streams and official YouTube and Vimeo embeds.

## Series playback in Alpha 30

- All clients use the shared series picker. It resumes the newest playable
  unfinished episode, ignoring stale positions for completed episodes.
  Without a resume point, it suggests the episode after the furthest watched
  episode in catalog order. After the finale, it offers the first missed
  episode or **Rewatch** from the beginning. Opening details never starts playback.
- Android guests use the existing 95% end threshold for local progress.
  Account completion still uses 85%. The main action and season selector are
  independent so browsing an older season keeps the resume shortcut available.
- Desktop manual completion waits for the watch-history write to succeed
  before clearing the pending position. A failed write keeps **Resume**.
  The local XPOP counter only advances for a newly recorded watch.

## Desktop discovery and reviews in Alpha 31

The desktop app and Android clients share the public music, profile and review
repositories. Android supplies app-specific cache locations through factories.
Desktop stores music and public social links under its platform cache directory.
The first visit to Search loads saved song credits and refreshes the index once
per session. Film searches and profiles still work from the catalog when the
network is unavailable. Use **People** for creator and athlete results and
**Titles** for films, series and soundtrack matches.

On desktop, **Reviews** opens a dedicated screen. The public feed loads without
a session. Opening **Rate & review** loads the signed-in viewer's score and
review separately. Only the save buttons submit changes. Failed saves keep the
draft on screen for retry. Closing the screen discards unsaved edits.

## Player credits and desktop stats in Alpha 32

The desktop side panel loads the same approved chapters and soundtrack rows
as Android. It sends no account token. Episodes use their canonical playback
key and have no film soundtrack lookup. Opening a tab positions the list near
the current cue. Time updates change the highlight without interrupting scrolling.
Timestamp buttons require a reported duration and a unique offset for songs.
The local player seeks through the YouTube or Vimeo SDK or the HTML video element.
The hosted player reloads the same route with an updated start time.
Escape closes the panel before leaving playback.

Desktop **Your stats** reads the existing owner-scoped stats API on entry.
Saved playback time is the sum of account positions, so manually marked titles
may contribute no time. Ratings and reviews link only to available catalog titles.
The desktop UI tests use a mock account. Run `node scripts/test-player-bridge.mjs`
for offline provider checks.

## Episode autoplay and fullscreen in Alpha 34

Settings offers Off, 5s, 8s (the default) and 15s on each device. Android
uses private playback preferences. Desktop writes only the seconds to
`~/.jumpflix/autoplay-seconds`. Off disables the end-of-episode lookup and
countdown. Completion tracking and manual episode selection stay active.

The shared next-episode picker follows the current playback key in catalog order
across seasons. It skips missing sources, stops at external handoffs and never
wraps to episode one. Autoplay starts the next episode at zero. The manual
resume shortcut still uses the most recent unfinished position.

Only a player end signal starts the countdown. The 85% watched
threshold does not start it. Android rechecks series availability through the
catalog API at the end of playback. A failed request leaves the player open.
Desktop uses the loaded series. Backgrounding Android, leaving the desktop
window or opening credits cancels the pending transition.

The desktop fullscreen toolbar collapses after 1.6 seconds of playback inactivity
with a 100 ms transition. Pausing, moving to the top edge or using a navigation
key reveals it. Escape closes credits or cancels the countdown first, then exits
fullscreen, then closes playback.

## XPOP

The Account screen displays the current total and its watching, rating, review,
and approved-contribution breakdown. The phone header links to that total. Scores use
the same weights as the website: 5 per watched item, 15 per rating, 25 per review,
and 10 per approved contribution unit (`xp_units`, rather than suggestion count).
Contributions submitted through the website are included; native suggestion forms
are not part of this build.

Native and phone-provider playback queue a completed watch at 85%, matching the
website threshold and provider/episode keys. The client writes through the existing
account-owned API and unique keys. Replaying an already-watched entry or editing a
rating/review does not add another scoring row. A legacy base movie watch is also
recognized. The popcorn reward notice follows a successful account update.

Pending completed watches survive restarts and remain bound to the account that
watched them. They retry on refresh/foreground restore; another account cannot claim
them. Anonymous viewing is never imported as earned XPOP after sign-in. Failed sync
keeps the previous total or an unavailable state, rather than inventing a zero score.
TV provider apps cannot report completion, so use **Mark watched** on the movie or
episode after viewing. Opening a provider app alone earns no points.

Open **Rate & review** in a title's activity section to choose a 1–10 rating or
explicitly post/edit a public review (up to 2,000 characters). These actions require
sign-in and a loaded account state. They use the existing RLS-protected tables;
the APK contains no service credentials. There are no schema/configuration changes.

Public reviews are visible directly on film and series details, including for
guests. Choose **Reviews** in the title actions to jump to the list. Entries show
the public author name (or Anonymous), date, edited status, and review text. Long
reviews expand with **Read full review**; **More reviews** loads the next page.
Posting/editing a review refreshes the list. Failed loads retain reviews already
on screen and offer a retry instead of claiming there are no reviews.

The list reads only the website's existing `reviews_with_author` public view,
scoped to the selected title, with stable timestamp/ID pagination. It sends no
account token and does not request user IDs or account email fields. Author names that
look like emails display only their local part, matching the website.

When signed in, the Account tab shows **Google connected** for a linked identity.
Otherwise **Connect Google account** uses the authenticated identity-linking flow
and keeps the current JUMPFLIX user ID. Google identities already owned by another
JUMPFLIX account produce a conflict instead of merging or switching users.
Supabase manual identity linking is enabled for this project; another deployment
must enable it in Auth settings before this connection option can work.

## Vimeo availability

The player preserves unlisted-video privacy hashes and catches provider privacy
errors, including errors sent before the Vimeo SDK is ready. It shows a native
explanation and an official-provider fallback. Owner restrictions are not bypassed.
On 2026-11-01, `Balancing Organisms` (223802198) returned HTTP 403 / `PrivacyError`
from Vimeo even outside this app. Other Vimeo titles can remain playable.

## User stats

Choose **Account → Your stats** after signing in. The screen shows the shared
XPOP total, watched film/series/episode entries, saved playback time, archive
progress, average rating and rating distribution, contribution status counts,
paginated rated titles, and the latest 20 reviews. Title links open JUMPFLIX.
Pull down at the top of the stats page to refresh. On TV, press Up at the top.
Screen readers also have a Refresh stats action; there is no refresh button.

Stats read the website's existing account RPCs and owner-scoped tables. Failed
refreshes keep the last loaded account snapshot and display an error; changing
accounts clears it. No backend deployment or schema changes are required.
Saved playback time is the sum of stored account positions, which may omit time
for manually marked watches.

## Creator and athlete profiles

Choose a name under **Created by** or **Featuring** in a film/series, or switch
Search to **People**. Profiles combine credited names using the website's canonical
normalization, show creator/athlete roles and unique title counts, and filter the
filmography by **All credits**, **Created by**, or **Featuring**. Related posters
open native film details. Back returns through film/profile history to the original
film or search; the people query and profile filter are retained.

Filmographies work from the saved catalog without an account. Public Instagram
handles come from the existing `person_profiles` read policy and are cached for
ten minutes. A failed link refresh retains saved links and leaves the filmography
available. No biography, photo, or contact information is inferred. Music artist
profiles are outside this feature, as requested. No website deployment or database
changes are required.

Film details and people profiles stay in the app; they have no redundant
**Open on JUMPFLIX** website button. Provider, Spotify, parkour.spot, and published
Instagram links remain available.

## Spots and songs

Film search also matches credited song titles and artists. The app downloads a
single public soundtrack index in pages, then performs searches locally alongside
title/creator/athlete matching. A complete successful index is saved for offline
search; partial/failed downloads retain the previous cache. Loading/unavailable
song credits are identified in Search, with a retry on failure. No website or
database change is required.

Choose **Spots & songs** in the film actions to jump past long cast lists, then
switch between the spot and song selectors. Film details show the website's
approved spots and published soundtrack. Expand an episode's details, then choose
**Spots & songs** to see that episode's chapters. Choose
**Play from** to start at a known timestamp, **Open on parkour.spot** for a location,
or **Open in Spotify** for a credited track. Manual songs without Spotify still appear.
Multiple songs sharing an imported timestamp are shown as untimed; the player does
not guess which one is active. Empty lists and failed requests have distinct states.

Series details put episodes before reviews and account activity. Choose a season
to see only its episodes, including named collections such as Extras. Each compact
row plays or resumes the episode directly, shows watched status or local progress,
and offers Rewatch from zero for watched episodes. Expand the row's details for
spots/songs and the account's Mark watched action. Season selection and episode
expansion survive rotation; both controls support touch and TV remote navigation.

The custom player offers **Spots & songs** alongside its controls, including in
phone landscape. It follows approved spot ranges and unambiguous song starts using
the player clock. Credits remain readable while paused, and selecting a cue seeks
the current video. If you switch to the official provider app, that app controls
whether it honors the cue and cannot display JUMPFLIX overlays.

Public chapters come from `/api/spot-chapters`; soundtrack rows use the existing
public read policy on `video_songs` and `songs`. No sign-in, database changes, or
website deployment is required. Each list is cached independently for ten minutes;
failed refreshes retain saved credits and offer a retry. These are credit browsing
features; editing/submitting suggestions continues on the website.

## Custom playback controls

The website's old player used Vidstack custom controls with official YouTube and
Vimeo providers underneath. Android now has native JUMPFLIX controls driven by
Media3 for direct/HLS sources and the official provider SDKs on both phones and TVs.
YouTube's [documented player options](https://developers.google.com/youtube/player_parameters#controls)
`controls=0` and `fs=0` remove its duplicate control
bar/fullscreen button; the native JUMPFLIX controls drive the official IFrame API.
The provider viewport stays unobscured, with YouTube branding and provider messages
intact. Vimeo retains its provider controls. Supported speeds depend on the
video/provider; an unavailable Vimeo control is a nonfatal message. On TV, D-pad focus stays in native controls and media keys drive both players.

JUMPFLIX controls auto-hide for native streams and embedded videos. Entering phone
fullscreen starts hiding them immediately during playback; a tap or D-pad press reveals
them without also activating a control. Paused playback keeps controls visible.
Scrubbing, open credits/speed menus, and touch exploration keep them available.
Show/hide uses a 100 ms fade; Android's animation-off setting removes that fade.
New input cancels an unfinished hide, and auto-hide waits two seconds after the
interaction ends, including held touches.
Hiding embed controls expands the provider viewport rather than hiding the video
with its surrounding layout. Fullscreen rotation keeps the existing player and
control visibility. Provider-owned fullscreen and TV provider apps keep
their own controls.

The catalog's JUMPFLIX Bunny CDN receives the public website referrer for manifest
and segment requests, as required by its existing configuration. Account tokens
are never attached to video requests.

## Build

Requires JDK 17 and an Android SDK with platform 35 and build-tools 35.0.0.
Set `JAVA_HOME` and `ANDROID_HOME`, or point `sdk.dir` in `local.properties` at
your SDK. The Gradle wrapper downloads and verifies Gradle 8.11.1.

On Windows, `scripts/build-windows.ps1` detects a configured JDK/SDK and standard SDK installation locations.

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n tv.jumpflix.android/tv.jumpflix.MainActivity
```

On macOS/Linux use `bash ./gradlew` in place of `gradlew.bat`.

## Backend and local development

The website remains in the separate `jumpflix.tv` repository. This client consumes:

- `GET /api/mobile/v1/catalog?offset=0&limit=200`
- `GET /api/mobile/v1/series/{slug}`

The default build uses https://www.jumpflix.tv. When refresh is unavailable, the app can browse its saved catalog or bundled snapshot. Streaming requires internet access.

For development against a website running on your Windows host:

```powershell
# In the jumpflix.tv checkout:
npm run dev -- --host 127.0.0.1 --port 5173

# In this checkout, for a USB-connected phone:
adb reverse tcp:5173 tcp:5173
.\gradlew.bat :app:assembleDebug -PjumpflixApiBaseUrl=http://127.0.0.1:5173
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
```

For an Android emulator, use `-PjumpflixApiBaseUrl=http://10.0.2.2:5173`.
Only debug builds permit cleartext to loopback/emulator host addresses.

Refresh the bundled public snapshot with Node.js 20+:

```powershell
node scripts/snapshot-catalog.mjs http://127.0.0.1:5173
```

## Testing phone and TV

Use your phone over ADB for playback, rotation, suspend/resume, and provider apps.
Use an Android TV emulator for focus, Back, search, scrolling, details, saving,
and native player controls. A successful build or emulator run is not evidence
of playback on real TV hardware. Provider embeds, codecs, audio, and performance
still need a TV/Google TV tester before claiming device support.

Provider-control bridge checks run without network requests:

```powershell
node --test scripts/test-player-bridge.mjs
```

The normal instrumentation suite skips the real-stream network smoke test. To
run that check explicitly against a chosen emulator, install the debug APK and
test APK, then run:

```powershell
adb -s emulator-5554 shell am instrument -w -r -e class tv.jumpflix.player.NativePlaybackSmokeTest -e nativePlaybackSmoke true tv.jumpflix.android.test/androidx.test.runner.AndroidJUnitRunner
```

It checks decoded HLS video, elapsed time, pause, seek, and mute using a real
catalog title. It requires internet access and does not establish audio quality
or real-device compatibility.

## License and upstream reuse

Native client source is **GPL-3.0-only**, independently of the website's license.
See [LICENSE](../LICENSE) and [THIRD_PARTY.md](../THIRD_PARTY.md). When distributing
binaries, provide the corresponding client source and required license notices.

Catalog metadata, JUMPFLIX branding, and third-party videos/artwork retain their
respective ownership and permissions; the code license does not grant media rights.
