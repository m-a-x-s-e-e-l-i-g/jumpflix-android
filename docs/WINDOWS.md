# Windows distribution

The [Windows workflow](../.github/workflows/windows.yml) builds from
`main`, runs the Rust tests and checks both Windows packages. Nothing
is published by this workflow. Bump both version definitions in
[windows.rc](../desktop-rust/windows.rc) together before each submission.
The Store version starts at 1.0.36.0 for the Alpha 36 code line. The first
component must be positive and the Store reserves the last component.

## Local check

Use PowerShell 7, Windows SDK, MinGW including windres and the
`stable-x86_64-pc-windows-gnu` Rust toolchain from the repository root.

```powershell
./desktop-rust/package.ps1
./desktop-rust/store.ps1 -Preflight
```

The check validates the executable metadata and Microsoft WebView2
signature. MakeAppx builds the MSIX and extracts it again for a file-by-file
SHA-256 comparison. The unsigned `jumpflix-preflight-*.msix` uses a local
identity. Never distribute it or upload it to the Store.

## Microsoft Store

1. [Register](https://storedeveloper.microsoft.com/) and reserve JUMPFLIX
   as an MSIX app. Copy the three public values from **Product identity**
   into GitHub repository variables.

   | Partner Center | Variable |
   | --- | --- |
   | Package/Identity/Name | `STORE_IDENTITY_NAME` |
   | Package/Identity/Publisher | `STORE_PUBLISHER` |
   | Package/Properties/PublisherDisplayName | `STORE_PUBLISHER_DISPLAY_NAME` |

2. Run **Windows distribution** on main with the Store identity option.
   Alternatively pass `-IdentityName`, `-Publisher` and `-PublisherDisplayName`
   to store.ps1 instead of `-Preflight`. Confirm that JUMPFLIX is the reserved
   display name. Extract the MSIX from the **msix-store** artifact.
3. Before public release, test the packaged app through a private audience
   or flight on Windows including browser sign-in, video playback, saving a
   session, update and removal. Check WebView2 availability. Review the
   [listing draft](STORE-LISTING.md), screenshots, rights to assets and
   content, privacy information, markets, age ratings and test access.
   Submit the MSIX in Partner Center. Microsoft signs the certified package.

## Portable ZIP via SignPath

1. After [Foundation approval](https://signpath.org/apply), connect only
   this repository. Require MFA and manual approval, restrict signing to
   the reviewed Windows workflow on main, and import
   [signpath.xml](../desktop-rust/signpath.xml) as the artifact configuration.
   The GitHub artifact is a ZIP containing only jumpflix.exe.
2. Restrict the **windows-signpath** GitHub environment to the main branch.
   Add a submitter-only token as secret `SIGNPATH_API_TOKEN`. Set environment
   variables `SIGNPATH_ORGANIZATION_ID`, `SIGNPATH_PROJECT_SLUG`,
   `SIGNPATH_POLICY_SLUG` and `SIGNPATH_ARTIFACT_SLUG` from SignPath.
   Keep the approval role separate from the automated submitter.
3. Run **Windows distribution** from main with the SignPath option.
   Check the source, dependencies, workflow, version and build in SignPath
   before approving. The job waits up to 30 minutes. It verifies the
   returned signature, publisher and version before packaging the ZIP.
4. Extract **windows-authenticode**, check the executable again and use
   the signed ZIP in the [release process](SIGNING.md). Include a
   **Code signing policy** link on the release page and update the
   status in the README and policy when approval is active.
