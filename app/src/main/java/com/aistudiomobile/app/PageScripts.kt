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
     * Keep AI Studio from following the bottom of a streaming reply. The
     * current viewport stays fixed until the user starts scrolling manually.
     */
    val REPLY_SCROLL_PIN = """
        (function () {
          if (window.top !== window) return;
          if (location.hostname !== 'aistudio.google.com') return;

          function isGenerate(url) {
            url = String(url || '');
            if (/BidiGenerateContent/i.test(url)) return false;
            return /GenerateContent\b/i.test(url);
          }

          var activeRequests = 0;
          var pinned = false;
          var anchorY = 0;
          var restoring = false;
          var originalScrollTo = window.scrollTo;
          var originalScrollBy = window.scrollBy;
          var originalScrollIntoView = Element.prototype.scrollIntoView;

          function begin() {
            if (activeRequests++ === 0) {
              anchorY = window.scrollY;
              pinned = true;
            }
          }

          function finish() {
            activeRequests = Math.max(0, activeRequests - 1);
            if (activeRequests === 0) pinned = false;
          }

          function allowManualScroll() {
            if (pinned) {
              pinned = false;
            }
          }

          window.addEventListener('wheel', allowManualScroll, { passive: true });
          window.addEventListener('touchmove', allowManualScroll, { passive: true });
          window.addEventListener('keydown', function (event) {
            var target = event.target;
            var tagName = target && target.tagName || '';
            if (/^(ArrowDown|ArrowUp|PageDown|PageUp|Home|End| )$/.test(event.key) &&
                !/^(INPUT|TEXTAREA|SELECT|BUTTON)$/.test(tagName) &&
                !(target && target.isContentEditable)) {
              allowManualScroll();
            }
          }, true);

          window.addEventListener('scroll', function () {
            if (!pinned || restoring || Math.abs(window.scrollY - anchorY) < 1) return;
            restoring = true;
            originalScrollTo.call(window, window.scrollX, anchorY);
            window.requestAnimationFrame(function () { restoring = false; });
          }, { passive: true });

          window.scrollTo = function () {
            if (!pinned) return originalScrollTo.apply(this, arguments);
          };
          window.scrollBy = function () {
            if (!pinned) return originalScrollBy.apply(this, arguments);
          };
          window.scroll = window.scrollTo;
          Element.prototype.scrollIntoView = function () {
            if (!pinned) return originalScrollIntoView.apply(this, arguments);
          };

          function watchResponse(response) {
            try {
              var body = response.clone().body;
              if (!body) { finish(); return; }
              var reader = body.getReader();
              function drain() {
                reader.read().then(function (chunk) {
                  if (chunk.done) finish();
                  else drain();
                }).catch(finish);
              }
              drain();
            } catch (e) {
              finish();
            }
          }

          var originalFetch = window.fetch;
          if (originalFetch) {
            window.fetch = function (input) {
              var url = typeof input === 'string' ? input : ((input && input.url) || '');
              if (!isGenerate(url)) return originalFetch.apply(this, arguments);
              begin();
              try {
                return originalFetch.apply(this, arguments).then(function (response) {
                  watchResponse(response);
                  return response;
                }, function (error) {
                  finish();
                  throw error;
                });
              } catch (error) {
                finish();
                throw error;
              }
            };
          }

          var originalOpen = XMLHttpRequest.prototype.open;
          var originalSend = XMLHttpRequest.prototype.send;
          XMLHttpRequest.prototype.open = function (method, url) {
            this.__aiStudioScrollPinUrl = String(url || '');
            return originalOpen.apply(this, arguments);
          };
          XMLHttpRequest.prototype.send = function () {
            if (isGenerate(this.__aiStudioScrollPinUrl)) {
              begin();
              this.addEventListener('loadend', finish, { once: true });
            }
            return originalSend.apply(this, arguments);
          };
        })();
    """.trimIndent()
}
