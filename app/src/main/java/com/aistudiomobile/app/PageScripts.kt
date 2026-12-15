package com.aistudiomobile.app

/**
 * Document-start scripts injected only into https://aistudio.google.com.
 * They talk to native code through the origin-locked AndroidBridge message
 * listener (see MainActivity.installBridge); neither script can run on, or
 * be reached from, any other origin.
 */
internal object PageScripts {

    /**
     * AI Studio can cache a bad per-page access token: GenerateContent then
     * answers 403 even though the same account works on a fresh page. Watch
     * for that shape and ask native code to reload once. Native code owns the
     * rate limit, so a blocked sessionStorage can never cause a reload loop.
     *
     * Real account errors (quota, usage limit) and region
     * blocks are NOT hidden or reloaded away: quota errors are left
     * for the site to display, region blocks are reported so the app can show
     * its region screen.
     */
    val SESSION_RECOVERY = """
        (function () {
          if (window.top !== window) return;
          if (location.hostname !== 'aistudio.google.com') return;

          function post(type) {
            try {
              if (window.AndroidBridge && typeof window.AndroidBridge.postMessage === 'function') {
                window.AndroidBridge.postMessage(JSON.stringify({ type: type }));
              }
            } catch (e) {}
          }

          function isGenerate(url) {
            url = String(url || '');
            if (/BidiGenerateContent/i.test(url)) return false;
            return /GenerateContent\b/i.test(url);
          }

          function inspect(status, text) {
            if (status !== 403) return;
            text = String(text || '');
            if (text.indexOf('Region not supported') >= 0) { post('regionBlocked'); return; }
            // Genuine account state: let AI Studio show its own message.
            if (/quota|usage limit/i.test(text)) return;
            post('sessionRecover');
          }

          var originalOpen = XMLHttpRequest.prototype.open;
          var originalSend = XMLHttpRequest.prototype.send;
          XMLHttpRequest.prototype.open = function (method, url) {
            try { this.__aiStudioUrl = String(url || ''); } catch (e) {}
            return originalOpen.apply(this, arguments);
          };
          XMLHttpRequest.prototype.send = function () {
            try {
              if (isGenerate(this.__aiStudioUrl)) {
                var xhr = this;
                xhr.addEventListener('loadend', function () {
                  try {
                    var text = '';
                    if (typeof xhr.responseText === 'string') text = xhr.responseText;
                    else if (xhr.response != null && xhr.responseType === 'json') text = JSON.stringify(xhr.response);
                    inspect(xhr.status, text);
                  } catch (e) {}
                });
              }
            } catch (e) {}
            return originalSend.apply(this, arguments);
          };

          var originalFetch = window.fetch;
          if (originalFetch) {
            window.fetch = function (input, init) {
              var url = typeof input === 'string' ? input : ((input && input.url) || '');
              var promise = originalFetch.apply(this, arguments);
              if (isGenerate(url)) {
                promise.then(function (response) {
                  if (response.status !== 403) return;
                  response.clone().text().then(function (text) {
                    inspect(response.status, text);
                  }).catch(function () {});
                }).catch(function () {});
              }
              return promise;
            };
          }
        })();
    """.trimIndent()

    /**
     * Pin the beginning of each new AI Studio reply while it streams. AI Studio
     * scrolls a nested chat container, so guard and anchor that container
     * rather than relying on window scroll position.
     */
    val SCROLL_ANCHOR = """
        (function () {
          if (window.top !== window) return;
          if (location.hostname !== 'aistudio.google.com') return;
          if (window.__aiStudioScrollAnchor) return;
          window.__aiStudioScrollAnchor = true;

          var ARM_WINDOW_MS = 45000;
          var SETTLE_MS = 3000;
          var MAX_PIN_MS = 10 * 60 * 1000;
          var TOP_OFFSET_PX = 170;

          var armedAt = 0;
          var pin = null;
          var applyingPin = false;

          function now() { return Date.now(); }

          function guardActive() {
            return !!pin || (armedAt > 0 && now() - armedAt < ARM_WINDOW_MS);
          }

          function installScrollGuard() {
            try {
              if (typeof Element !== 'undefined' && Element.prototype) {
                ['scrollTo', 'scrollBy', 'scrollIntoView'].forEach(function (name) {
                  var original = Element.prototype[name];
                  if (typeof original !== 'function') return;
                  Element.prototype[name] = function () {
                    if (guardActive() && !applyingPin) return;
                    return original.apply(this, arguments);
                  };
                });
                var descriptor = Object.getOwnPropertyDescriptor(Element.prototype, 'scrollTop');
                if (descriptor && descriptor.set && descriptor.configurable) {
                  var originalSet = descriptor.set;
                  var originalGet = descriptor.get;
                  Object.defineProperty(Element.prototype, 'scrollTop', {
                    configurable: true,
                    enumerable: descriptor.enumerable,
                    get: function () { return originalGet.call(this); },
                    set: function (value) {
                      if (guardActive() && !applyingPin && pin &&
                          pin.scrollers.indexOf(this) >= 0) return;
                      originalSet.call(this, value);
                    }
                  });
                }
              }
              ['scrollTo', 'scrollBy'].forEach(function (name) {
                var original = window[name];
                if (typeof original !== 'function') return;
                window[name] = function () {
                  if (guardActive() && !applyingPin) return;
                  return original.apply(window, arguments);
                };
              });
            } catch (e) {
            }
          }

          var knownTurns = new WeakSet();
          var baselineReady = false;

          function turns() {
            return document.querySelectorAll('ms-chat-turn');
          }

          function turnRole(turn) {
            var role = turn.getAttribute && turn.getAttribute('data-turn-role');
            if (role) return role.toLowerCase();
            if (turn.querySelector('.user-prompt-container, [data-turn-role="User"]')) return 'user';
            if (turn.querySelector('.model-prompt-container, [data-turn-role="Model"]')) return 'model';
            return '';
          }

          function isScrollable(el) {
            if (!el) return false;
            var style = window.getComputedStyle(el);
            var overflowY = style ? style.overflowY : '';
            return (overflowY === 'auto' || overflowY === 'scroll' || overflowY === 'overlay') &&
              el.scrollHeight > el.clientHeight + 4;
          }

          function scrollersFor(turn) {
            var found = [];
            function add(el) { if (el && found.indexOf(el) < 0) found.push(el); }
            var named = document.querySelector('ms-autoscroll-container');
            if (named) {
              add(named);
              if (named.querySelectorAll) {
                var inner = named.querySelectorAll('div, section, main');
                for (var j = 0; j < inner.length; j++) {
                  if (isScrollable(inner[j])) add(inner[j]);
                }
              }
            }
            var el = turn;
            while (el && el !== document.body) {
              if (isScrollable(el)) add(el);
              el = el.parentElement;
            }
            add(document.scrollingElement || document.documentElement);
            return found;
          }

          function latestModelTurn() {
            var list = turns();
            for (var i = list.length - 1; i >= 0; i--) {
              if (turnRole(list[i]) === 'model') return list[i];
            }
            return null;
          }

          function anchorScrollTop(container, turn) {
            var cRect = container.getBoundingClientRect();
            var tRect = turn.getBoundingClientRect();
            var top = container.scrollTop + (tRect.top - cRect.top) - TOP_OFFSET_PX;
            var max = Math.max(0, container.scrollHeight - container.clientHeight);
            return Math.max(0, Math.min(top, max));
          }

          function isGenerating() {
            var buttons = document.querySelectorAll('button, [role="button"]');
            for (var i = 0; i < buttons.length; i++) {
              var label = (buttons[i].getAttribute('aria-label') || buttons[i].textContent || '').trim().toLowerCase();
              if (label === 'stop' || label.indexOf('stop generating') === 0) return true;
            }
            return !!document.querySelector('[aria-busy="true"]');
          }

          function applyPin() {
            if (!pin) return;
            if (!pin.turn.isConnected) {
              var replacement = latestModelTurn();
              if (!replacement) { pin = null; return; }
              pin.turn = replacement;
              pin.scrollers = scrollersFor(replacement);
              pin.lastHeight = replacement.offsetHeight || 0;
              pin.lastGrowthAt = now();
            }
            if (now() - pin.startedAt > MAX_PIN_MS) { pin = null; return; }
            var height = pin.turn.offsetHeight || 0;
            if (height !== pin.lastHeight) {
              pin.lastHeight = height;
              pin.lastGrowthAt = now();
            } else if (!isGenerating() && now() - pin.lastGrowthAt > SETTLE_MS &&
                now() - pin.startedAt > SETTLE_MS) {
              pin = null;
              return;
            }
            applyingPin = true;
            pin.applying = true;
            for (var i = 0; i < pin.scrollers.length; i++) {
              var scroller = pin.scrollers[i];
              var target = anchorScrollTop(scroller, pin.turn);
              if (Math.abs(scroller.scrollTop - target) > 2) {
                scroller.scrollTop = target;
              }
            }
            applyingPin = false;
            requestAnimationFrame(function () { if (pin) pin.applying = false; });
          }

          function startPin(turn) {
            pin = {
              turn: turn,
              scrollers: scrollersFor(turn),
              startedAt: now(),
              lastGrowthAt: now(),
              lastHeight: turn.offsetHeight || 0
            };
            applyPin();
            var observer = new MutationObserver(function () {
              if (!pin) { observer.disconnect(); return; }
              applyPin();
            });
            observer.observe(turn, { childList: true, subtree: true, characterData: true });
            var timer = setInterval(function () {
              if (!pin) { clearInterval(timer); observer.disconnect(); return; }
              applyPin();
            }, 50);
          }

          function arm() { armedAt = now(); }

          document.addEventListener('click', function (event) {
            var el = event.target;
            var button = el && el.closest ? el.closest('button, [role="button"]') : null;
            if (!button) return;
            var label = (button.getAttribute('aria-label') || button.textContent || '').toLowerCase();
            if (/\brun\b|\bsend\b|submit/.test(label)) arm();
          }, true);

          document.addEventListener('keydown', function (event) {
            if (event.key !== 'Enter') return;
            var el = event.target;
            var tag = el && el.tagName ? el.tagName.toLowerCase() : '';
            if (tag === 'textarea' || (el && el.isContentEditable)) {
              if (event.ctrlKey || event.metaKey || !event.shiftKey) arm();
            }
          }, true);

          document.addEventListener('scroll', function (event) {
            if (!pin || pin.applying) return;
            if (pin.scrollers.indexOf(event.target) >= 0 || event.target === document) {
              applyPin();
            }
          }, true);

          ['touchmove', 'wheel'].forEach(function (type) {
            document.addEventListener(type, function () {
              pin = null;
              armedAt = 0;
            }, { passive: true, capture: true });
          });
          document.addEventListener('keydown', function (event) {
            if (['PageDown', 'PageUp', 'End', 'Home', 'ArrowDown', 'ArrowUp', ' '].indexOf(event.key) >= 0) {
              var el = event.target;
              var tag = el && el.tagName ? el.tagName.toLowerCase() : '';
              if (tag !== 'textarea' && tag !== 'input' && !(el && el.isContentEditable)) {
                pin = null;
                armedAt = 0;
              }
            }
          }, true);

          var scanScheduled = false;
          function scheduleScan() {
            if (scanScheduled) return;
            scanScheduled = true;
            requestAnimationFrame(function () { scanScheduled = false; scanTurns(); });
          }

          function scanTurns() {
            var list = turns();
            var fresh = [];
            for (var i = 0; i < list.length; i++) {
              if (!knownTurns.has(list[i])) { knownTurns.add(list[i]); fresh.push(list[i]); }
            }
            if (!baselineReady || fresh.length === 0) return;
            if (fresh.length > 2) return;
            for (var j = 0; j < fresh.length; j++) {
              var turn = fresh[j];
              var role = turnRole(turn);
              if (role === 'user') { arm(); continue; }
              if (role === 'model' && now() - armedAt < ARM_WINDOW_MS) {
                armedAt = 0;
                (function (modelTurn) {
                  requestAnimationFrame(function () { startPin(modelTurn); });
                  setTimeout(function () { if (pin && pin.turn === modelTurn) applyPin(); }, 350);
                })(turn);
              }
            }
          }

          function begin() {
            scanTurns();
            setTimeout(function () { scanTurns(); baselineReady = true; }, 2500);
            var observer = new MutationObserver(scheduleScan);
            observer.observe(document.documentElement, { childList: true, subtree: true });
          }

          installScrollGuard();
          if (document.readyState === 'loading') {
            document.addEventListener('DOMContentLoaded', begin, true);
          } else {
            begin();
          }
        })();
    """.trimIndent()
}
