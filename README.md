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
  <img alt="Target SDK" src="https://img.shields.io/badge/targetSdk-35-blue" />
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
- ⬇️ **Downloads** — handles `https`, `blob:`, and `data:` downloads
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
- **Target / Compile SDK:** 35

## 📦 Build

### Requirements

- Android SDK 35
- JDK 17
- Gradle 8.9+

### Build release APK

```bash
ANDROID_HOME=/path/to/android-sdk gradle :app:assembleRelease
```

The APK will be generated at:

```text
app/build/outputs/apk/release/app-release.apk
```

## 📁 Project Structure

```text
app/
├── src/main/java/com/aistudiomobile/app/   # Main activity and app logic
├── src/main/res/                            # Layouts, drawables, themes, strings
└── src/main/AndroidManifest.xml             # App manifest and permissions
```

## ⚠️ Notes

- This is an **unofficial** client and is not affiliated with Google.
- Google AI Studio availability depends on your account and region.
- The app uses a WebView-based approach to preserve the official AI Studio web experience.

## 📄 License

This project is available under the [MIT License](LICENSE).
