## AI Studio Mobile v1.1.3

- **Scroll anchoring, properly**: counter-scrolling after the site moved the view kept losing. Now the site's auto-scroll is blocked at the source while a reply generates — its scroll calls are no-ops, so the view stays exactly where the reply started. Scrolling yourself releases the lock instantly.

Install over v1.1.2 normally.
