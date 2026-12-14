## AI Studio Mobile v1.1.2

- **Scroll anchoring, again**: v1.1.1 still let the view chase the end of the reply. The pin now locks every candidate scroll container (not just the first guess), snaps back immediately on site scroll events, and follows the reply if the page swaps its element when streaming starts.
- **Permission-denied recovery**: a stale cached token can make every prompt fail with "Permission denied. Please check your account permissions and project settings." (clearing cache fixed it). The app now reloads once automatically for that error shape; quota/usage-limit errors are still shown as-is.

Install over v1.1.1 normally.
