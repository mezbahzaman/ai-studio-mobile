// Simulate AI Studio's nested chat scroller and verify the reply stays pinned
// at its beginning while streaming, until the reader scrolls manually.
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
const mutationCallbacks = [];
let turns = [];
let generating = true;
const stopButton = { getAttribute: () => null, textContent: 'Stop' };

const container = {
  scrollTop: 0,
  scrollHeight: 5000,
  clientHeight: 800,
  getBoundingClientRect: () => ({ top: 0 }),
  querySelectorAll: () => []
};

function makeTurn(role, top) {
  return {
    isConnected: true,
    offsetHeight: 400,
    parentElement: container,
    getAttribute: name => name === 'data-turn-role' ? role : null,
    querySelector: () => null,
    getBoundingClientRect: () => ({ top: top - container.scrollTop })
  };
}

const sandbox = {
  console,
  setTimeout,
  setInterval,
  clearInterval,
  WeakSet,
  Date,
  Math,
  JSON,
  location: { hostname: 'aistudio.google.com' },
  requestAnimationFrame: callback => { callback(); return 1; },
  MutationObserver: class {
    constructor(callback) { this.callback = callback; mutationCallbacks.push(callback); }
    observe() {}
    disconnect() {}
  },
  document: {
    readyState: 'complete',
    body: {},
    documentElement: {},
    scrollingElement: container,
    querySelectorAll: selector => selector === 'ms-chat-turn'
      ? turns.slice()
      : (selector.indexOf('button') === 0 && generating ? [stopButton] : []),
    querySelector: selector => selector === 'ms-autoscroll-container' ? container : null,
    addEventListener: (type, callback) => {
      (listeners[type] = listeners[type] || []).push(callback);
    }
  }
};

class FakeElement {
  scrollTo() { this.scrollTop = 9999; }
  scrollBy() { this.scrollTop = 9999; }
  scrollIntoView() { this.scrollTop = 9999; }
}

Object.defineProperty(FakeElement.prototype, 'scrollTop', {
  configurable: true,
  get() { return this._scrollTop || 0; },
  set(value) { this._scrollTop = value; }
});
Object.setPrototypeOf(container, FakeElement.prototype);
container._scrollTop = container.scrollTop;
delete container.scrollTop;
sandbox.Element = FakeElement;
sandbox.window = sandbox;
sandbox.window.top = sandbox;
sandbox.window.getComputedStyle = () => ({ overflowY: 'auto' });

vm.createContext(sandbox);
vm.runInContext(match[1], sandbox);

const fireMutations = () => mutationCallbacks.slice().forEach(callback => callback());
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));

(async () => {
  await sleep(2600);
  turns = [makeTurn('User', 1000)];
  fireMutations();

  const model = makeTurn('Model', 1400);
  turns.push(model);
  container.scrollTop = 4200;
  fireMutations();
  assert.strictEqual(container.scrollTop, 1230, 'pin begins at the start of the reply');

  container.scrollTop = 4600;
  model.offsetHeight = 900;
  fireMutations();
  assert.strictEqual(container.scrollTop, 1230, 'pin holds while the reply grows');

  container.scrollTo(0, 9999);
  assert.strictEqual(container.scrollTop, 1230, 'site scrollTo is blocked while pinned');
  container.scrollTop = 9999;
  assert.strictEqual(container.scrollTop, 1230, 'site scrollTop writes are blocked');

  await sleep(3400);
  container.scrollTop = 4600;
  fireMutations();
  assert.strictEqual(container.scrollTop, 1230, 'pin holds through the thinking phase');

  (listeners.touchmove || []).forEach(callback => callback({}));
  container.scrollTop = 2000;
  fireMutations();
  assert.strictEqual(container.scrollTop, 2000, 'manual scrolling releases the pin');

  console.log('scroll-anchor: all assertions passed');
})().catch(error => {
  console.error(error);
  process.exitCode = 1;
});
