# Paper Launcher releases

Paper Launcher by Evan ships as a single APK for ARM64 and 32-bit ARM phones running Android 12 or later. Its Android ID is `app.paper.launcher`. It installs separately from Paper Preview and keeps its own settings.

## Configure signing once

In [Settings → Secrets and variables → Actions](https://github.com/EvanSunde/paper-launcher/settings/secrets/actions), use **New repository secret** for each value.

| Secret | Value |
| --- | --- |
| `KEYSTORE_BASE64` | The complete binary JKS or PKCS12 keystore encoded as Base64 |
| `KEYSTORE_PASSWORD` | Password that opens the keystore |
| `KEY_ALIAS` | Alias of the private signing key inside the keystore |
| `KEY_PASSWORD` | Private key password. Omit this if it matches the keystore password. |

Keep an offline backup of the keystore, alias and passwords. Future updates require the same signing key. Base64 is reversible. Keep it out of chats, commits, workflow inputs and logs. Certificate details are public in a signed APK. For a new certificate, use Evan as the common name if you want that credit in the certificate too.

To encode an existing keystore on Linux or macOS, run the following locally and copy the contents of the resulting file into the secret. Remove the temporary file afterwards.

```sh
(umask 077 && base64 < paper-release.jks | tr -d '\r\n' > paper-release.jks.b64)
```

On Windows, copy the value to the clipboard in PowerShell. Clear the clipboard after saving the secret.

```powershell
Set-Clipboard -Value ([Convert]::ToBase64String([IO.File]::ReadAllBytes((Resolve-Path .\paper-release.jks).Path)))
```

## Run manually

1. Open [Actions → Paper Launcher APK](https://github.com/EvanSunde/paper-launcher/actions/workflows/release.yml). Select **Run workflow** on `main`.
2. Leave **Publish** unchecked for a signed build only. Download the artifact under the completed run, unzip it and test the APK. The artifact expires after 14 days.
3. To publish, run the workflow on the intended `main` revision with **Publish** checked. This builds again, verifies the signature, package, version, label and alignment, then publishes the APK and SHA-256 file on [GitHub Releases](https://github.com/EvanSunde/paper-launcher/releases). The release uses the run's exact commit. GitHub records the automated publisher and the release notes credit Evan.
4. For later releases, increase `versionCode` and set a new numeric `versionName` such as `0.18.1` in `app/build.gradle.kts`. Publication refuses to reuse a tag.

The workflow has no push, pull request or schedule trigger. The build job uses read-only repository access and supplies signing secrets only to the signing step after Gradle exits. Only the optional publication job requests write access. No key material is included in the artifact.
