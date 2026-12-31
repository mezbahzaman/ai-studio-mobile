<div align="center">
  <img src="assets/hero.webp" alt="AI Studio Mobile" width="144" />
  <h1>AI Studio Mobile</h1>
  <p><strong>A focused Android home for Google AI Studio.</strong></p>
  <p>
    Use the official AI Studio experience in a lightweight Android shell—with native navigation,
    file handling, and a scroll experience designed for reading as responses stream.
  </p>
  <p>
    <a href="https://github.com/mezbahzaman/ai-studio-mobile/releases/latest"><strong>Download the latest release</strong></a>
    ·
    <a href="https://aistudio.google.com/">Open Google AI Studio</a>
    ·
    <a href="https://github.com/mezbahzaman/ai-studio-mobile/issues">Report an issue</a>
  </p>
  <p>
    <a href="https://github.com/mezbahzaman/ai-studio-mobile/actions/workflows/build.yml">
      <img src="https://github.com/mezbahzaman/ai-studio-mobile/actions/workflows/build.yml/badge.svg?branch=main" alt="Build status" />
    </a>
    <a href="https://github.com/mezbahzaman/ai-studio-mobile/releases/latest">
      <img src="https://img.shields.io/github/v/release/mezbahzaman/ai-studio-mobile?display_name=tag" alt="Latest release" />
    </a>
    <a href="LICENSE">
      <img src="https://img.shields.io/github/license/mezbahzaman/ai-studio-mobile" alt="MIT License" />
    </a>
    <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 8.0 and newer" />
  </p>
</div>

---

## About

AI Studio Mobile wraps the **official Google AI Studio website** in an Android app. It keeps the
real AI Studio interface front and center while adding the platform integrations that make it
comfortable to use on a phone: persistent sign-in, Android link handling, file pickers, downloads,
and recovery from common WebView and network failures.

This project does not provide or modify AI Studio itself. Features and availability are determined
by Google, your account, and your region.

## Highlights

| Area | What you get |
| --- | --- |
| **AI Studio experience** | The official site in a focused, full-screen Android WebView. |
| **Reading responses** | Keep your place while a response streams; manual scrolling remains available during generation. |
| **Sign-in and links** | Persistent WebView sign-in, in-app OAuth popups, and AI Studio link handling after Android allows this app to open `aistudio.google.com`. |
| **Files** | Upload files or capture photos and video; save web, blob, and data URL downloads to `Downloads/AI Studio`. |
| **Voice and Live** | Microphone and camera access can be granted to AI Studio after Android permission approval. |
| **Recovery** | Retry screens for network errors, supported-region detection, stale session recovery, and renderer-crash handling. |
| **Native fit** | Android back navigation, edge-to-edge dark UI, system font scaling, and pinch-to-zoom support. |

## Install

1. Open [Releases](https://github.com/mezbahzaman/ai-studio-mobile/releases/latest) and download the latest APK.
2. Verify the download with the accompanying `.sha256` file if desired:

   ```bash
   sha256sum -c ai-studio-mobile-v1.2.13.apk.sha256
   ```

   On macOS, use `shasum -a 256 -c ai-studio-mobile-v1.2.13.apk.sha256`.

3. Install the APK. Android may ask you to allow installation from your browser or file manager.
4. Open the app and sign in to Google AI Studio.
5. On Android 12 or newer, allow this app to open AI Studio links: **Settings → Apps → AI Studio Mobile → Open by default**, then enable `aistudio.google.com`. The app also offers this step after the first successful load. Until then, tapped AI Studio links open in the browser.

**Requirements:** Android 8.0 (API 26) or newer. AI Studio access still requires a supported
Google account and region.

For updates, install a newer APK over the existing app. Official releases are signed for in-place
updates and include a SHA-256 checksum.

## Privacy and security

- No analytics, advertising, or tracking are included.
- Google sign-in data stays in the app's private WebView storage. App data is excluded from cloud
  backup and device transfer.
- The JavaScript-to-native message bridge is restricted to the verified AI Studio HTTPS origin and
  main frame.
- In-app navigation uses an exact host allowlist over HTTPS. Other web links open outside the
  signed-in WebView; unsafe schemes, mixed content, local file access, and geolocation are blocked.
- Microphone and camera requests are limited to AI Studio and require Android runtime permission.
- SSL certificate errors are never bypassed.

The app requests network access, network-state access, microphone and camera permissions for
features that need them, and legacy storage permission on Android 9 and older for downloads.

## Build from source

### Requirements

- JDK 17
- Android SDK Platform 36
- Node.js for the scroll-anchor regression test

The Gradle wrapper is included.

```bash
git clone https://github.com/mezbahzaman/ai-studio-mobile.git
cd ai-studio-mobile
./gradlew assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

### Tests and lint

```bash
./gradlew testDebugUnitTest lintDebug lintRelease
node tools/scroll-anchor.test.js
```

The GitHub Actions build runs unit tests, Android lint, debug assembly, and the scroll regression
test on pushes to `main` and pull requests.

### Release signing

Release builds must use the project's release keystore. Configure it locally in a gitignored
`keystore.properties` file:

```properties
storeFile=/path/to/release.keystore
storePassword=...
keyAlias=...
keyPassword=...
```

Alternatively, set `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD`.
Without a release keystore, Gradle signs a local release build with the debug key; **do not
distribute that APK**. Keep the official release key private and backed up—Android requires the
same signing identity for app updates.

```bash
./gradlew assembleRelease
```

The repository's Release workflow builds and validates signed APKs, verifies their signatures, and
publishes the APK and checksum to GitHub Releases when the app version changes on `main` or the
workflow is run manually.

## Project layout

```text
app/src/main/java/com/aistudiomobile/app/
  MainActivity.kt          Android shell, WebView lifecycle, navigation, permissions, downloads
  ClearSessionActivity.kt  Private launcher shortcut that clears the signed-in session
  AppLogic.kt              Host/origin rules and other pure app helpers
  DataUrlDecoder.kt        Streaming, byte-preserving data URL decoding
  PageScripts.kt           AI Studio-only session and scroll behavior
app/src/main/res/    Layouts, themes, icons, backup rules, and app shortcuts
app/src/test/        JVM unit tests
tools/               WebView scroll behavior regression test
.github/workflows/   CI build and signed release workflows
```

## Contributing

Bug reports and focused pull requests are welcome. Before opening a pull request, run the tests and
lint above and describe the behavior you verified. Never commit signing keys, `keystore.properties`,
credentials, or personal data.

## Disclaimer

AI Studio Mobile is an independent, unofficial project. It is not affiliated with, endorsed by, or
sponsored by Google. Google AI Studio and Google are trademarks of Google LLC.

## License

Distributed under the [MIT License](LICENSE).
