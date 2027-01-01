# Microsoft Store listing draft

**JUMPFLIX** · Entertainment · English (US) · Windows desktop x64

## Short description

Discover parkour and freerunning films. Find a favorite athlete, explore a
soundtrack or pick up a film where you left off.

## Description

Explore the JUMPFLIX archive of parkour films and series. Browse new
arrivals, shuffle the archive or search for a title, athlete, filmmaker or
song. Open a film to read reviews and explore its spots and soundtrack.

Watch available videos in the app. You can browse as a guest or sign in
with a JUMPFLIX account to sync your watch history and lists, write reviews
and see your viewing stats and XPOP.

Internet access and Microsoft Edge WebView2 Runtime are required for online
features. Playback depends on each provider. Some videos open in your
browser and may require separate access.

## Links

- [Website](https://www.jumpflix.tv/)
- [Support](https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/issues)
- [Privacy](https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/blob/main/docs/DESKTOP-PRIVACY.md)
- [Source and license](https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android)

## Certification notes

The runFullTrust capability launches the existing Rust Win32 desktop
application. It hosts a WebView2 window, uses the default browser and a
temporary loopback callback for optional Google sign-in, and supports
optional credential storage in Windows Credential Manager. It runs under
the current user without elevation.

Start as a guest. Browse New, open a film and start playback. Press Escape
to leave full screen. Try Search and save a title to the guest list.
Account sync requires a JUMPFLIX account. Supply any required reviewer
credentials privately in Partner Center using a dedicated test account.
