'use strict';
const fs = require('fs');
const path = require('path');
const assert = require('assert');
const vm = require('vm');
const root = path.join(__dirname, '..');
const kt = fs.readFileSync(path.join(root,
  'app/src/main/java/com/aistudiomobile/app/PageScripts.kt'), 'utf8');
const activity = fs.readFileSync(path.join(root,
  'app/src/main/java/com/aistudiomobile/app/MainActivity.kt'), 'utf8');
const startMarker = 'val REPLY_SCROLL_PIN = """';
const endMarker = '""".trimIndent()';
const start = kt.indexOf(startMarker);
assert(start >= 0, 'reply scroll pin script must exist');
const scriptStart = start + startMarker.length;
const scriptEnd = kt.indexOf(endMarker, scriptStart);
assert(scriptEnd > scriptStart, 'reply scroll pin script must be terminated');
assert(activity.includes('PageScripts.REPLY_SCROLL_PIN'),
  'reply scroll pin script must be installed in the WebView');

const listeners = Object.create(null);
let finishStream;
const window = {
  top: null,
  scrollX: 0,
  scrollY: 120,
  addEventListener(name, callback) {
    (listeners[name] ||= []).push(callback);
  },
  requestAnimationFrame(callback) {
    callback();
  },
  scrollTo(x, y) {
    this.scrollX = x;
    this.scrollY = y;
  },
  scrollBy(x, y) {
    this.scrollY += y;
  },
  fetch() {
    return Promise.resolve({
      clone: () => ({
        body: {
          getReader: () => ({
            read: () => new Promise(resolve => { finishStream = resolve; })
          })
        }
      })
    });
  }
};
window.top = window;

class Element {
  scrollIntoView() {
    this.scrolledIntoView = true;
  }
}

class XMLHttpRequest {
  addEventListener(name, callback) {
    if (name === 'loadend') this.finish = callback;
  }
  open() {}
  send() {}
}

vm.runInNewContext(kt.slice(scriptStart, scriptEnd), {
  window,
  location: { hostname: 'aistudio.google.com' },
  Element,
  XMLHttpRequest,
  Math,
  String,
  Promise
});

async function testReplyScrollPin() {
  await window.fetch('https://aistudio.google.com/GenerateContent');
  window.scrollTo(0, 400);
  assert.strictEqual(window.scrollY, 120, 'programmatic scroll should be pinned');

  window.scrollY = 400;
  listeners.scroll[0]();
  assert.strictEqual(window.scrollY, 120, 'direct scroll should restore the pin');

  listeners.keydown[0]({
    key: ' ',
    target: { tagName: 'DIV', isContentEditable: true }
  });
  window.scrollTo(0, 500);
  assert.strictEqual(window.scrollY, 120, 'typing in an editor should not release the pin');

  listeners.wheel[0]();
  window.scrollTo(0, 500);
  assert.strictEqual(window.scrollY, 500, 'manual scrolling should release the pin');

  finishStream({ done: true });
  await new Promise(resolve => setImmediate(resolve));
}

testReplyScrollPin().then(() => {
  console.log('scroll-anchor: reply stays pinned until manual scroll');
}).catch(error => {
  console.error(error);
  process.exitCode = 1;
});
