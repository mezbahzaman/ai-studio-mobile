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
     * Manual jump-to-reply controls. Auto-scroll anchoring was removed at
     * the user's request after it kept losing to the site; scrolling is
     * AI Studio's default. These helpers only run when the reader taps the
     * native up/down buttons: up goes to the start of the latest model
     * reply, down goes to the very end.
     */
    val JUMP = """
        (function () {
          if (window.top !== window) return;
          if (location.hostname !== 'aistudio.google.com') return;
          if (window.__aiStudioJump) return;
          function scroller() {
            var named = document.querySelector('ms-autoscroll-container');
            var candidates = [];
            if (named) {
              candidates.push(named);
              var inner = named.querySelectorAll('div, section, main');
              for (var i = 0; i < inner.length; i++) candidates.push(inner[i]);
            }
            candidates.push(document.scrollingElement || document.documentElement);
            var best = null;
            for (var j = 0; j < candidates.length; j++) {
              var el = candidates[j];
              if (el && el.scrollHeight > el.clientHeight + 4 &&
                  (!best || el.scrollHeight > best.scrollHeight)) best = el;
            }
            return best;
          }
          window.__aiStudioJump = function (where) {
            var el = scroller();
            if (!el) return;
            if (where === 'end') { el.scrollTop = el.scrollHeight; return; }
            var turns = document.querySelectorAll('ms-chat-turn');
            for (var i = turns.length - 1; i >= 0; i--) {
              var role = (turns[i].getAttribute('data-turn-role') || '').toLowerCase();
              if (role === 'model') {
                var cRect = el.getBoundingClientRect();
                var tRect = turns[i].getBoundingClientRect();
                el.scrollTop = Math.max(0, el.scrollTop + (tRect.top - cRect.top) - 170);
                return;
              }
            }
            el.scrollTop = 0;
          };
        })();
    """.trimIndent()
}
