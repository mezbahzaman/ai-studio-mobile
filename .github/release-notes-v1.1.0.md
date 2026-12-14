## AI Studio Mobile v1.1.0

Security and correctness fixes from a full audit, plus a reading-experience change.

### New behavior
- **Reply scroll anchoring** — after you send a prompt, the view stays at the start of the reply while it streams, instead of jumping to the end. Scroll down when you're ready; the next prompt re-anchors.
- **Sign out shortcut** — long-press the app icon → *Sign out* clears the session and cookies.
- AI Studio links now open in the app.

### Security
- Native bridge is origin-locked to `https://aistudio.google.com` (previously reachable from any frame).
- Removed shipped scroll-diagnostics code that wrote to Downloads.
- Microphone/camera are only ever granted to AI Studio itself; geolocation is denied.
- The signed-in session is excluded from cloud backup and device transfer.
- Internal pages are an exact-match HTTPS allowlist; other Google pages open in a Custom Tab.
- Certificate errors cancel the load; unknown URL schemes are blocked.

### Fixes
- Blob downloads stream in chunks with a size cap (large audio/video exports no longer risk running out of memory) and come from the correct page.
- Unicode (e.g. Bengali) download filenames are preserved.
- Renderer crash reloads the page you were on, with a crash-loop guard.
- File picker handles extension-style accept lists and cleans up camera captures.
- Session recovery no longer hides real quota/permission errors.
- Popup back navigates popup history; pinch zoom and system font size are respected; 60 Hz refresh cap removed.

### Build
- Target SDK 36, Gradle wrapper included, unit tests and CI added.
- Release APK is signed with a proper release key.

> **Installing over v1.0.0:** v1.0.0 was signed with a debug key, so Android cannot update it in place. Uninstall the old app once, install v1.1.0, and sign in again. Future updates will install normally.
