// Simulates AI Studio's DOM shape (ms-autoscroll-container + ms-chat-turn)
// and verifies the reply scroll anchoring in PageScripts.kt: after sending,
// the view pins to the start of the model reply, site auto-scroll to the
// end is countered while streaming, and a reader scroll releases the pin.
// Run: node tools/scroll-anchor.test.js
'use strict';
const fs = require('fs');
const path = require('path');
const vm = require('vm');
const assert = require('assert');

const kt = fs.readFileSync(path.join(__dirname, '..',
  'app/src/main/java/com/aistudiomobile/app/PageScripts.kt'), 'utf8');
const match = kt.match(/val SCROLL_ANCHOR = """([\s\S]*?)"""\.trimIndent\(\)/);
assert(match, 'SCROLL_ANCHOR script not found');
const script = match[1];

const listeners = {};
const mutationCallbacks = [];
let turns = [];
let generating = true;
const stopButton = { getAttribute: () => null, textContent: 'Stop' };

const container = {
  scrollTop: 0, scrollHeight: 5000, clientHeight: 800,
  getBoundingClientRect: () => ({ top: 0 }),
  querySelectorAll: () => [],
};
function makeTurn(role, top) {
  return {
    isConnected: true, offsetHeight: 400, parentElement: container,
    getAttribute: (n) => (n === 'data-turn-role' ? role : null),
    querySelector: () => null,
    getBoundingClientRect: () => ({ top: top - container.scrollTop }),
  };
}

const sandbox = {
  console, setTimeout, setInterval, clearInterval, WeakSet, Date, Math, JSON,
  location: { hostname: 'aistudio.google.com' },
  requestAnimationFrame: (fn) => { fn(); return 1; },
  MutationObserver: class {
    constructor(cb) { this.cb = cb; mutationCallbacks.push(cb); }
    observe() {}
    disconnect() {}
  },
  document: {
    readyState: 'complete',
    body: {}, documentElement: {}, scrollingElement: container,
    querySelectorAll: (sel) => (sel === 'ms-chat-turn' ? turns.slice() : (sel.indexOf('button') === 0 && generating ? [stopButton] : [])),
    querySelector: (sel) => (sel === 'ms-autoscroll-container' ? container : null),
    addEventListener: (type, fn) => { (listeners[type] = listeners[type] || []).push(fn); },
  },
};
class FakeElement {
  scrollTo() { this.scrollTop = 9999; }
  scrollBy() { this.scrollTop = 9999; }
  scrollIntoView() { this.scrollTop = 9999; }
}
Object.defineProperty(FakeElement.prototype, 'scrollTop', {
  configurable: true,
  get() { return this._scrollTop || 0; },
  set(v) { this._scrollTop = v; },
});
sandbox.Element = FakeElement;
Object.setPrototypeOf(container, FakeElement.prototype);
container._scrollTop = container.scrollTop;
delete container.scrollTop;
sandbox.window = sandbox;
sandbox.window.top = sandbox;
sandbox.window.getComputedStyle = () => ({ overflowY: 'auto' });
vm.createContext(sandbox);
vm.runInContext(script, sandbox);

const fireMutations = () => mutationCallbacks.slice().forEach((cb) => cb());
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

(async () => {
  await sleep(2600); // baseline period: history must not pin
  turns = [makeTurn('User', 1000)];
  fireMutations(); // user turn arms
  const model = makeTurn('Model', 1400);
  turns.push(model);
  container.scrollTop = 4200; // site jumps to the end
  fireMutations(); // model turn appears -> pin to its start (1400 - 170)
  assert.strictEqual(container.scrollTop, 1230, 'pins to reply start');

  container.scrollTop = 4600; // streaming auto-scroll to end
  model.offsetHeight = 900; // reply grows
  fireMutations();
  assert.strictEqual(container.scrollTop, 1230, 'holds pin while streaming');

  // Site auto-scroll is blocked at the source while pinned.
  container.scrollTo(0, 9999);
  assert.strictEqual(container.scrollTop, 1230, 'guard blocks scrollTo');
  container.scrollTop = 9999;
  assert.strictEqual(container.scrollTop, 1230, 'guard blocks scrollTop set');

  // Thinking phase: no growth for >3s while Stop is present must NOT
  // release the pin (regression: pin expired before text streamed).
  await sleep(3400);
  container.scrollTop = 4600;
  fireMutations();
  assert.strictEqual(container.scrollTop, 1230, 'pin holds through thinking phase');

  (listeners.touchmove || []).forEach((fn) => fn({})); // reader scrolls
  container.scrollTop = 2000;
  fireMutations();
  assert.strictEqual(container.scrollTop, 2000, 'reader scroll releases pin');

  console.log('scroll-anchor: all assertions passed');
  process.exit(0);
})().catch((e) => { console.error(e); process.exit(1); });
