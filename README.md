<p align="center">
  <img src="assets/icon.png" alt="AI Studio Mobile logo" width="96" />
</p>

# AI Studio Mobile

A lightweight Android client for [Google AI Studio](https://aistudio.google.com).

AI Studio Mobile wraps the official AI Studio web app in a native Android shell, so you can use it like an app instead of a browser tab: it stays signed in, opens AI Studio links directly, handles file uploads and downloads, and recovers gracefully from network and session errors. It adds no interface of its own on top of AI Studio — what you see is the real product, full screen.

> **Unofficial project.** AI Studio Mobile is not affiliated with, endorsed by, or sponsored by Google. Google AI Studio is a trademark of Google LLC. Availability of AI Studio depends on your Google account and region.

## Download

Get the latest APK from the [Releases page](https://github.com/mezbahzaman/ai-studio-mobile/releases).

- Requires Android 8.0 (API 26) or newer.
- Install the APK directly; no account is needed beyond your Google sign-in inside the app.
- Updates install over previous versions. Every release is signed with the same key and includes a SHA-256 checksum file you can verify against.

## Features

- **Persistent Google sign-in** — session cookies are kept between launches, with popup/OAuth flows handled in-app.
- **Native navigation** — Android back gesture and button follow WebView history; external links open in Chrome Custom Tabs.
- **File uploads** — attach files from storage or capture photos and video with the camera.
- **Downloads** — `https:`, `blob:`, and `data:` downloads are saved to `Downloads/AI Studio`, streamed in chunks with a size cap so large exports cannot exhaust memory. Non-ASCII filenames are preserved.
- **Microphone and camera** — web permission requests are honoured for AI Studio's voice and Live features, and only ever for the `aistudio.google.com` origin.
- **Session recovery** — if AI Studio's cached session token goes stale (the "Permission denied / Failed to generate content" error), the app reloads once automatically instead of leaving every prompt broken.
- **Error handling** — offline and crash screens with retry, region-block detection, and automatic recovery if the WebView renderer is killed.
- **Sign out** — long-press the app icon and choose *Sign out* to clear the session and cookies.
- **Edge-to-edge dark UI** — proper status/navigation bar and keyboard inset handling, system font-size respected, pinch zoom supported.

## Privacy and security

- The app contains no analytics, advertising, or tracking of any kind.
- Your Google session lives only in the app's private WebView storage. App data is excluded from cloud backup and device-to-device transfer.
- Native code is reachable from web content only through an origin-locked bridge that accepts messages solely from `https://aistudio.google.com` in the main frame.
- Navigation is restricted to an exact allowlist of Google hosts over HTTPS; everything else opens in the browser. Mixed content, file access, and geolocation are disabled, and SSL errors are never bypassed.
- Permissions requested: Internet, network state, microphone, and camera (the last two only when you use features that need them), plus legacy storage access on Android 9 and older for saving downloads.

## Building from source

Requirements: JDK 17 and the Android SDK (platform 36). The Gradle wrapper is included.

```bash
git clone https://github.com/mezbahzaman/ai-studio-mobile.git
cd ai-studio-mobile
./gradlew assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

### Release builds and signing

Release signing uses your own keystore, which is never committed to the repository. Configure it either with a gitignored `keystore.properties` file in the project root:

```properties
storeFile=/path/to/release.keystore
storePassword=...
keyAlias=...
keyPassword=...
```

or with the `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` environment variables (this is how CI signs official releases, from repository secrets). Without a configured keystore, release builds fall back to the debug key and Gradle warns not to publish the result — Android only accepts updates signed with the same key as the installed app, so keep a backup of your keystore.

```bash
./gradlew assembleRelease
```

### Tests and lint

```bash
./gradlew testDebugUnitTest lintDebug lintRelease
node tools/scroll-anchor.test.js
```

CI runs these on every push and pull request. Pushing a version bump to `main` (or running the Release workflow manually) builds, lints, signature-verifies, and publishes a signed APK with its SHA-256 checksum as a GitHub Release.

## Tech stack

- Kotlin, single-activity architecture
- AndroidX (Core, AppCompat, Activity, Lifecycle, Browser, WebKit) and Material 3
- Android WebView with document-start scripts for session recovery and reply scroll pinning
- Gradle 8.14.9, Android Gradle Plugin 8.13.2, compile/target SDK 36, min SDK 26

## Project structure

```text
app/src/main/java/com/aistudiomobile/app/
  MainActivity.kt   WebView shell, navigation, downloads, permissions, recovery
  AppLogic.kt       Pure helpers (host allowlist, filenames, accept types)
  PageScripts.kt    Scripts injected into aistudio.google.com only
app/src/main/res/   Layouts, themes, strings, backup and shortcut rules
app/src/test/       Unit tests
.github/workflows/  CI build and signed release workflows
```

## Contributing

Issues and pull requests are welcome. Please keep changes focused, run the tests and lint before submitting, and do not commit keystores, `keystore.properties`, or any credentials.

## License

[MIT](LICENSE)
