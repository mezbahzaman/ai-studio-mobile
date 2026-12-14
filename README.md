<p align="center">
  <img src="assets/hero.webp" alt="AI Studio Mobile" width="220" />
</p>

<h1 align="center">AI Studio Mobile</h1>

<p align="center">
  A minimal, native-feeling Android wrapper for <a href="https://aistudio.google.com">Google AI Studio</a>.
</p>

<p align="center">
  <img alt="Platform" src="https://img.shields.io/badge/platform-Android-3DDC84?logo=android&logoColor=white" />
  <img alt="Min SDK" src="https://img.shields.io/badge/minSdk-26-blue" />
  <img alt="Target SDK" src="https://img.shields.io/badge/targetSdk-36-blue" />
  <img alt="Language" src="https://img.shields.io/badge/language-Kotlin-7F52FF?logo=kotlin&logoColor=white" />
  <img alt="License" src="https://img.shields.io/badge/license-MIT-green" />
</p>

---

## ✨ Overview

**AI Studio Mobile** brings Google AI Studio to Android as a lightweight WebView app — no extra chrome, no floating controls, just the full AI Studio experience in a clean native shell.

## 🚀 Features

- 🔐 **Google sign-in support** — compatible WebView setup with cookie/session handling
- 🧭 **Native back navigation** — Android gesture/back behavior with WebView history
- 🪟 **Popup & OAuth handling** — supports `window.open` flows in an in-app dialog
- 🌐 **External links** — opens outside links via Chrome Custom Tabs
- 🎙️ **Mic & camera permissions** — handles web permission requests for media features
- 📎 **File uploads** — file picker with camera capture support
- ⬇️ **Downloads** — handles `https`, `blob:`, and `data:` downloads (chunked, size-capped)
- 📜 **Reply scroll anchoring** — after you send a prompt, the view stays at the start of the reply while it streams instead of jumping to the end; scroll when you're ready, and the next prompt re-anchors
- 🔒 **Origin-locked bridge** — native code is only reachable from `https://aistudio.google.com`; mic/camera are only ever granted to that origin
- 🚪 **Sign out** — long-press the app icon → *Sign out* clears the session and cookies
- ⌨️ **Edge-to-edge layout** — proper status/navigation bar and IME inset handling
- 📶 **Offline/error screen** — simple retry UI when the page can’t load
- 🛡️ **Session recovery** — auto-recovers from stale AI Studio session-token 403 errors
- 🔄 **Renderer recovery** — restores the WebView if the renderer crashes
- 🌙 **Dark, minimal UI** — clean look with a lightweight loading indicator

## 📱 Screenshots

<p align="center">
  <img src="assets/hero.webp" alt="AI Studio Mobile hero" width="280" />
</p>

## 🛠️ Tech Stack

- **Language:** Kotlin
- **Build:** Gradle (Kotlin DSL)
- **UI:** AndroidX, Material 3, SplashScreen
- **Web:** Android WebView / AndroidX WebKit
- **Min SDK:** 26
- **Target / Compile SDK:** 36

## 📦 Build

### Requirements

- Android SDK 36
- JDK 17
- Gradle wrapper included (8.14.3) — no separate Gradle install needed

### Build release APK

```bash
ANDROID_HOME=/path/to/android-sdk ./gradlew :app:assembleRelease
```

### Release signing

Release builds are signed with your own keystore when one is configured,
either through a gitignored `keystore.properties` file in the project root:

```properties
storeFile=/path/to/release.keystore
storePassword=...
keyAlias=...
keyPassword=...
```

or through the `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and
`KEY_PASSWORD` environment variables (for CI). Without a configured
keystore the release build falls back to the debug key and Gradle warns
not to publish that APK. Keystores and `keystore.properties` are
gitignored — never commit them, and keep a backup: Android only accepts
updates signed with the same key.

### Tests

```bash
./gradlew testDebugUnitTest lintDebug
node tools/scroll-anchor.test.js
```

The APK will be generated at:

```text
app/build/outputs/apk/release/app-release.apk
```

## 📁 Project Structure

```text
app/
├── src/main/java/com/aistudiomobile/app/   # MainActivity, AppLogic (pure helpers), PageScripts (injected JS)
├── src/main/res/                            # Layouts, drawables, themes, strings
└── src/main/AndroidManifest.xml             # App manifest and permissions
```

## ⚠️ Notes

- This is an **unofficial** client and is not affiliated with Google.
- Google AI Studio availability depends on your account and region.
- The app uses a WebView-based approach to preserve the official AI Studio web experience.

## 📄 License

This project is available under the [MIT License](LICENSE).
