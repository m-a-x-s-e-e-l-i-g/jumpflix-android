# Code signing policy

## Check a GitHub download

Each file has a companion `.sigstore.json` bundle on the
[release page](https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/releases).
Download the file and its bundle into the same folder. Install
[Cosign](https://docs.sigstore.dev/cosign/system_config/installation/) 3.x.
For example, verify the Linux archive from Alpha 36 before extracting it.

```sh
cosign verify-blob jumpflix-linux-x64.tar.gz \
  --bundle jumpflix-linux-x64.tar.gz.sigstore.json \
  --certificate-identity https://github.com/m-a-x-s-e-e-l-i-g/jumpflix-android/.github/workflows/sign-release.yml@refs/heads/main \
  --certificate-oidc-issuer https://token.actions.githubusercontent.com
```

Look for **Verified OK** and a successful exit code. For other downloads,
change both filenames. For releases signed at publication, replace
`@refs/heads/main` with `@refs/tags/<exact-release-tag>`. The original files
for Alpha 25, 27 and 36 were signed retrospectively from `main`. These
signatures authenticate the download bytes approved by the workflow.
They do not attest how the original builds were produced.

Windows Authenticode and Apple notarization are separate from Sigstore.
Windows may still warn about the .exe. The macOS application has an ad hoc
signature. Neither platform checks a detached Cosign bundle automatically.

## Windows distribution

The current portable alphas have detached Sigstore signatures only.
We are preparing an application for free code signing provided by
[SignPath.io](https://signpath.io/), certificate by
[SignPath Foundation](https://signpath.org/). We have not received approval.
Only releases explicitly marked as Authenticode signed use this channel.
The Microsoft Store will sign its own MSIX packages after certification.

- **Author, reviewer and signing approver** — [Max Seelig](https://github.com/m-a-x-s-e-e-l-i-g).
  External contributions require maintainer review. Each signing request
  requires manual review of the source commit, build and release contents.
  Require MFA for GitHub and SignPath access.
- **Scope** — Only the project's own `jumpflix.exe` built on GitHub Actions
  from reviewed `main` is eligible. The bundled WebView2 loader retains its
  Microsoft signature. Verify the executable with
  `Get-AuthenticodeSignature .\jumpflix.exe` and check for a valid
  SignPath Foundation signature on releases that advertise it.
- **Privacy** — See the [desktop policy](DESKTOP-PRIVACY.md) for catalog
  requests, video providers, account sync and local data.
- **Packaging and approval** — See the [Windows release guide](WINDOWS.md).

## Android and Android TV

One package, `tv.jumpflix.android`, covers both. Use the Android SDK's
`apksigner verify --verbose --print-certs jumpflix-android.apk` to check the
APK and compare the certificate SHA-256 digest with the intended channel.

| Channel | Certificate SHA-256 |
| --- | --- |
| Public Alpha 25, 27 and 36 (debug) | `85a717c880abc920d1ca67de4096d122adf6da29add6a9bc954e6c5cbd1ae5fb` |
| Permanent release key | `7f087ca91050364c57150bfcd845bbabed6f836990917216af4d396e5050391d` |

Keep the public alpha installed until a compatible migration build is
available. An APK signed only with the permanent key cannot update the
old debug-signed APK directly. Uninstalling clears device-local data.

## Maintainers

1. Bump the Android version code and name in `app/build.gradle.kts`.
   [Signed Android APK](../.github/workflows/signed-android.yml) runs on
   changes to this file on `main` or manually from `main`. Its Gradle build
   runs without signing credentials. A fresh runner signs the APK, checks
   the digest above and returns the **jumpflix-android-release** artifact.
   The debug and intermediate unsigned artifacts are for testing only.
2. Keep the two encrypted secrets `JUMPFLIX_KEYSTORE_B64` and
   `JUMPFLIX_KEYSTORE_PASSWORD` in the `android-release` environment limited
   to the main branch. The PKCS12 alias is `jumpflix`. Keep a separate
   encrypted backup. Never commit signing keys or expose them to pull requests.
3. Before changing the public Android channel, plan the upgrade from the
   alpha certificate. Android 13+ can use a locally prepared signing lineage
   and an intermediate APK. Keep the old debug key off CI. Verify upgrades
   on target devices before distributing a transition APK.
4. Stage all downloads in a draft release. Create `SHA256SUMS.txt` with
   one SHA-256 entry per payload, including `INSTALL.md` if present.
   Use filenames starting with `jumpflix-` for binaries. Publish a
   `v`-prefixed tag. The [release workflow](../.github/workflows/sign-release.yml)
   checks every digest before keyless signing and verifies the bundles before
   adding them to the published release. It never replaces existing assets.
5. Check the workflow result and verify downloads independently. If a
   release was created by another workflow using `GITHUB_TOKEN`, or if
   a run needs a retry, run **Sign release downloads** manually on
   `main` with the exact tag. The release must allow additional assets.
   Check the source and hashes before authorizing a manual run.
