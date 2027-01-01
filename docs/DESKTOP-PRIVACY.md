# JUMPFLIX desktop privacy policy

This policy covers the Rust JUMPFLIX desktop client for Windows, Linux and
macOS. It supplements the [JUMPFLIX service policy](https://www.jumpflix.tv/privacy-policy),
which describes the account service, retention, privacy choices and how to
contact the project.

## Browsing as a guest

The app requests the catalog from JUMPFLIX on launch. It fetches artwork,
title information and playback data as needed. Network requests expose
connection information such as your IP address to the services hosting that
content. You can browse without creating an account. The app keeps a local
catalog cache and WebView profile, including your guest list, preferences
and site storage. Other people using the same operating system account may
see those items.

## Optional account features

Signing in sends authentication data to the JUMPFLIX account service
([Supabase](https://supabase.com/privacy)). Google sign-in uses your
browser and returns to the app through a temporary local callback. If you
choose **Keep me signed in**, the app stores your account ID and refresh
token in your operating system's credential store. It keeps a local flag
to know when to restore your session. Sign out before sharing a device or
uninstalling. The app removes the saved sign-in on successful sign-out.

When signed in, the app syncs viewing progress and account actions such as
lists, ratings and reviews. The service uses this information for your
history, statistics and XPOP. Public reviews, public lists and public
profile information may be visible to others. Avoid posting private
information. Removing the app does not delete your server account.

## Video and other services

Playback can connect directly to media hosts and embedded players.
[Google and YouTube](https://policies.google.com/privacy),
[Vimeo](https://vimeo.com/privacy) and other providers may receive playback
requests and use cookies or similar storage under their own policies.
The Windows client uses [Microsoft Edge WebView2](https://privacy.microsoft.com/privacystatement).
Opening external pages uses your default browser.

To remove local guest data, close the app and clear its local app data.
This also removes local preferences. For account deletion or privacy
requests, use the [JUMPFLIX contact options](https://www.jumpflix.tv/privacy-policy).
