// Scroll anchoring was removed at the user's request (2026-12-15): the app
// uses AI Studio's default scroll behavior. This guards against it creeping
// back in. Run: node tools/scroll-anchor.test.js
'use strict';
const fs = require('fs');
const path = require('path');
const assert = require('assert');
const kt = fs.readFileSync(path.join(__dirname, '..',
  'app/src/main/java/com/aistudiomobile/app/PageScripts.kt'), 'utf8');
assert(!kt.includes('SCROLL_ANCHOR'), 'scroll anchor script must stay removed');
assert(!kt.includes('installScrollGuard'), 'scroll guard must stay removed');
console.log('scroll-anchor: removed, default behavior confirmed');
