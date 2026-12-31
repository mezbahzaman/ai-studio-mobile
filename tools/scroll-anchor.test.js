// Verify scroll position is captured on prompt submission, held against
// nested WebView scrolling, and released by a deliberate user gesture.
'use strict';
const fs = require('fs');
const path = require('path');
const vm = require('vm');
const assert = require('assert');

const root = path.join(__dirname, '..');
const kt = fs.readFileSync(path.join(root,
  'app/src/main/java/com/aistudiomobile/app/PageScripts.kt'), 'utf8');
const activity = fs.readFileSync(path.join(root,
  'app/src/main/java/com/aistudiomobile/app/MainActivity.kt'), 'utf8');
const match = kt.match(/val SCROLL_ANCHOR = """([\s\S]*?)"""\.trimIndent\(\)/);
assert(match, 'SCROLL_ANCHOR script not found');
assert(activity.includes('PageScripts.SCROLL_ANCHOR'),
  'scroll anchor script must be installed in the WebView');

const listeners = {};
let mutationCallback;
let generating = false;
let now = 1000;
let nextTimerId = 0;
let fullPageScans = 0;
const timers = new Map();
function fakeSetTimeout(callback, delay) {
  const timerId = ++nextTimerId;
  timers.set(timerId, { callback, delay: delay || 0 });
  return timerId;
}
function fakeClearTimeout(timerId) { timers.delete(timerId); }
function runPendingTimers(maxDelay = 180) {
  const due = [];
  for (const [timerId, timer] of timers.entries()) {
    if (timer.delay <= maxDelay) {
      due.push(timer.callback);
      timers.delete(timerId);
    }
  }
  due.forEach(callback => callback());
}
const documentElement = {
  nodeType: 1,
  querySelectorAll: () => [container, nestedScroller, promptEditor, sendButton, shadowHost]
};

function makeElement(tagName, attrs, initialTop) {
  const element = {
    nodeType: 1,
    tagName: tagName.toUpperCase(),
    scrollHeight: 5000,
    clientHeight: 800,
    scrollWidth: 100,
    clientWidth: 100,
    isConnected: true,
    textContent: '',
    getAttribute(name) { return attrs[name] || null; },
    querySelectorAll: () => []
  };
  element._scrollTop = initialTop || 0;
  Object.setPrototypeOf(element, Element.prototype);
  return element;
}

class Element {
  scrollTo(x, y) { this.scrollTop = y; }
  scrollBy(x, y) { this.scrollTop += y; }
  scrollIntoView() { this.scrollTop = 9999; }
}
Object.defineProperty(Element.prototype, 'scrollTop', {
  configurable: true,
  get() { return this._scrollTop || 0; },
  set(value) { this._scrollTop = value; }
});
Object.defineProperty(Element.prototype, 'scrollLeft', {
  configurable: true,
  get() { return this._scrollLeft || 0; },
  set(value) { this._scrollLeft = value; }
});

const container = makeElement('div', {}, 2400);
const nestedScroller = makeElement('section', {}, 35);
const promptEditor = makeElement('textarea', {}, 0);
const sendButton = makeElement('button', { 'aria-label': 'Run' }, 0);
const stopButton = makeElement('button', { 'aria-label': 'Stop' }, 0);
const shadowRoot = {
  querySelectorAll(selector) {
    if (selector === '*') fullPageScans++;
    if (selector === 'button, [role="button"]' && generating) return [stopButton];
    return [];
  },
  querySelector() { return null; }
};
const shadowHost = makeElement('ai-studio-toolbar', {}, 0);
shadowHost.shadowRoot = shadowRoot;

class XMLHttpRequest {
  constructor() { this.listeners = {}; }
  addEventListener(type, callback) { this.listeners[type] = callback; }
  open(method, url) { this.url = url; }
  send() {}
  finish() { if (this.listeners.loadend) this.listeners.loadend(); }
}

class MutationObserver {
  constructor(callback) { mutationCallback = callback; }
  observe() {}
}
class FakeDate extends Date {
  static now() { return now; }
}
let finishFetchStream;

const document = {
  documentElement,
  scrollingElement: container,
  body: {},
  querySelectorAll(selector) {
    if (selector === '*') {
      fullPageScans++;
      return [shadowHost];
    }
    return [];
  },
  querySelector() { return null; },
  addEventListener(type, callback) {
    (listeners[type] = listeners[type] || []).push(callback);
  }
};
const window = {
  top: null,
  fetch: () => Promise.resolve({
    clone: () => ({
      body: {
        getReader: () => ({
          read: () => new Promise(resolve => { finishFetchStream = resolve; })
        })
      }
    })
  }),
  scrollTo() { container.scrollTop = 9999; },
  scrollBy() { container.scrollTop += 9999; },
  getComputedStyle: () => ({ overflowY: 'auto', overflowX: 'hidden' })
};
window.top = window;

vm.runInNewContext(match[1], {
  window,
  document,
  location: { hostname: 'aistudio.google.com' },
  Element,
  XMLHttpRequest,
  MutationObserver,
  Date: FakeDate,
  setTimeout: fakeSetTimeout,
  clearTimeout: fakeClearTimeout,
  Map,
  WeakSet
});

function fire(type, event) {
  (listeners[type] || []).forEach(callback => callback(event));
}
const pathEvent = el => ({ target: el, composedPath: () => [el, document] });

(async () => {
  fire('pointerdown', pathEvent(sendButton));
  assert.strictEqual(container.scrollTop, 2400, 'send starts at current page position');
  assert.strictEqual(nestedScroller.scrollTop, 35, 'nested scroll position is captured');

  container.scrollTop = 4990;
  nestedScroller.scrollTop = 900;
  assert.strictEqual(container.scrollTop, 2400, 'page auto-scroll is blocked');
  assert.strictEqual(nestedScroller.scrollTop, 35, 'nested auto-scroll is blocked');
  nestedScroller.scrollIntoView();
  nestedScroller.scrollTo(0, 9999);
  assert.strictEqual(nestedScroller.scrollTop, 35, 'element scroll methods are blocked');

  container._scrollTop = 4990; // Simulate browser-native scrolling bypassing JS setters.
  fire('scroll', { target: container });
  assert.strictEqual(container.scrollTop, 2400, 'native scroll event restores captured position');

  fire('touchmove', {});
  container.scrollTop = 2000;
  assert.strictEqual(container.scrollTop, 2000, 'manual scrolling releases the lock');

  container.scrollTop = 3100;
  await window.fetch('https://aistudio.google.com/GenerateContent');
  container.scrollTop = 4990;
  assert.strictEqual(container.scrollTop, 3100, 'generation request is a fallback lock trigger');

  let touchPrevented = false;
  fire('touchmove', {
    cancelable: true,
    preventDefault() { touchPrevented = true; }
  });
  assert(!touchPrevented, 'touch remains usable during a tracked fetch stream');
  container._scrollTop = 4700;
  fire('scroll', { target: container });
  assert.strictEqual(container.scrollTop, 4700, 'touch scroll updates the pinned position');
  runPendingTimers();
  container._scrollTop = 4900;
  fire('scroll', { target: container });
  assert.strictEqual(container.scrollTop, 4700, 'auto-scroll holds at the user-selected position');

  let wheelPrevented = false;
  fire('wheel', {
    cancelable: true,
    preventDefault() { wheelPrevented = true; }
  });
  assert(!wheelPrevented, 'wheel events are not canceled during a tracked fetch stream');
  container._scrollTop = 4600;
  fire('scroll', { target: container });
  assert.strictEqual(container.scrollTop, 4600, 'wheel scroll updates the pinned position');
  runPendingTimers();

  let keyPrevented = false;
  fire('keydown', {
    key: 'PageDown',
    cancelable: true,
    target: nestedScroller,
    composedPath: () => [nestedScroller, document],
    preventDefault() { keyPrevented = true; }
  });
  assert(!keyPrevented, 'keyboard interaction is not canceled during generation');
  container._scrollTop = 4500;
  fire('scroll', { target: container });
  assert.strictEqual(container.scrollTop, 4500, 'keyboard scrolling updates the pinned position');
  runPendingTimers();

  generating = true;
  fire('touchmove', { cancelable: true, preventDefault() {} });
  container._scrollTop = 2500;
  fire('scroll', { target: container });
  assert.strictEqual(container.scrollTop, 2500, 'Stop indicator in shadow DOM allows manual movement');
  runPendingTimers();
  container._scrollTop = 4990;
  fire('scroll', { target: container });
  assert.strictEqual(container.scrollTop, 2500, 'Stop indicator keeps the updated manual position');

  generating = false;
  now += 10001; // Fallback when the response stream never signals completion.
  fire('touchmove', { cancelable: true, preventDefault() {} });
  container.scrollTop = 2100;
  assert.strictEqual(container.scrollTop, 2100, 'stale request state cannot lock scrolling forever');

  finishFetchStream({ done: true });
  await new Promise(resolve => setImmediate(resolve));
  container.scrollTop = 3100;
  fire('pointerdown', pathEvent(sendButton));
  await window.fetch('https://aistudio.google.com/GenerateContent');
  container.scrollTop = 4990;
  assert.strictEqual(container.scrollTop, 3100, 'next generation locks at the current position');
  generating = true; // Stop control can remain visible briefly after the stream ends.
  finishFetchStream({ done: true });
  await new Promise(resolve => setImmediate(resolve));
  now += 401;
  const scansBeforeInputBurst = fullPageScans;
  for (let index = 0; index < 20; index++) {
    fire('wheel', { cancelable: true, preventDefault() {} });
  }
  assert(
    fullPageScans - scansBeforeInputBurst <= 2,
    'generation indicator DOM scan is cached across a burst of input events'
  );
  fire('touchmove', { cancelable: true, preventDefault() {} });
  container._scrollTop = 2200;
  fire('scroll', { target: container });
  assert.strictEqual(container.scrollTop, 2200, 'manual scrolling works during request handoff grace');
  runPendingTimers();
  now += 401;
  fire('touchmove', { cancelable: true, preventDefault() {} });
  container.scrollTop = 2000;
  assert.strictEqual(container.scrollTop, 2000, 'scroll unlocks promptly after fetch completion');

  const xhr = new XMLHttpRequest();
  xhr.open('POST', 'https://aistudio.google.com/GenerateContent');
  container.scrollTop = 1500;
  xhr.send();
  container.scrollTop = 4990;
  assert.strictEqual(container.scrollTop, 1500, 'XHR generation captures and holds the position');
  xhr.finish();
  now += 401;
  fire('touchmove', { cancelable: true, preventDefault() {} });
  container.scrollTop = 1800;
  assert.strictEqual(container.scrollTop, 1800, 'scroll unlocks promptly after XHR completion');

  container.scrollTop = 1200;
  fire('keydown', {
    key: 'Enter',
    shiftKey: false,
    target: promptEditor,
    composedPath: () => [promptEditor, document]
  });
  container.scrollTop = 4900;
  assert.strictEqual(container.scrollTop, 1200, 'prompt keyboard submission locks its position');

  const dynamicScroller = makeElement('div', {}, 20);
  mutationCallback([{ addedNodes: [dynamicScroller] }]);
  dynamicScroller._scrollTop = 400;
  fire('scroll', { target: dynamicScroller });
  assert.strictEqual(dynamicScroller.scrollTop, 20, 'new scrollers are captured during a response');

  generating = false;
  now += 300;
  fire('touchmove', { cancelable: true, preventDefault() {} });
  container.scrollTop = 900;
  fire('pointerdown', pathEvent(sendButton));
  container.scrollTop = 4900;
  assert.strictEqual(container.scrollTop, 900, 'unused send still locks immediately');
  await window.fetch('https://aistudio.google.com/GenerateContent');
  runPendingTimers(2000);
  container.scrollTop = 4900;
  assert.strictEqual(container.scrollTop, 900, 'generation keeps the lock past the unused-send timeout');
  finishFetchStream({ done: true });
  await new Promise(resolve => setImmediate(resolve));
  now += 401;
  fire('touchmove', { cancelable: true, preventDefault() {} });
  container.scrollTop = 900;
  fire('pointerdown', pathEvent(sendButton));
  container.scrollTop = 4900;
  assert.strictEqual(container.scrollTop, 900, 'unused send still locks immediately');
  runPendingTimers(2000);
  container.scrollTop = 1400;
  assert.strictEqual(container.scrollTop, 1400, 'lock releases if generation never starts');

  console.log('scroll-anchor: all assertions passed');
})().catch(error => {
  console.error(error);
  process.exitCode = 1;
});
