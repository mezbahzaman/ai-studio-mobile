## Stability and performance audit

- Require the exact HTTPS origin and default port for trusted in-app navigation, media permissions, bridge messages, and authenticated downloads.
- Reduce repeated page-wide checks during scroll gestures to keep scrolling responsive during generation.
- Preserve binary data when saving percent-encoded data URLs.
- Prevent stale media and picker requests from surviving renderer recovery or sign-out.
- Apply system font-size changes without restarting the app.
