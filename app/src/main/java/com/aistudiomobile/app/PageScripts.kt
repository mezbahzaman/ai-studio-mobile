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
     * Hold AI Studio's scrollables at the prompt position, or at the latest
     * position chosen by the user during generation.
     */
    val SCROLL_ANCHOR = """
        (function () {
          if (window.top !== window) return;
          if (location.hostname !== 'aistudio.google.com') return;
          if (window.__aiStudioScrollAnchor) return;
          window.__aiStudioScrollAnchor = true;

          var frozen = false;
          var restoring = false;
          var manualScrolling = false;
          var manualScrollTimer = null;
          var positions = new Map();
          var observedRoots = new WeakSet();
          var activeGenerationRequests = 0;
          var generationRequestStartedAt = 0;
          var trackedGenerationRequest = false;
          var generationRequestCompletedAt = 0;
          var generatingIndicatorCache = false;
          var generatingIndicatorCheckedAt = 0;
          var freezeWatchdog = null;
          var observer = new MutationObserver(onMutations);

          function remember(el) {
            if (!positions.has(el)) {
              positions.set(el, { top: el.scrollTop, left: el.scrollLeft });
            }
          }

          function isScrollable(el) {
            if (!el || !el.scrollHeight || !el.clientHeight) return false;
            if (el.scrollHeight <= el.clientHeight + 1 &&
                el.scrollWidth <= el.clientWidth + 1) return false;
            var style = window.getComputedStyle(el);
            return !!style && /(auto|scroll|overlay)/.test(style.overflowY + ' ' + style.overflowX);
          }

          function scan(root) {
            if (!root) return;
            if (root.nodeType === 1 && (isScrollable(root) ||
                root === document.scrollingElement || root === document.documentElement)) {
              remember(root);
            }
            if (root.shadowRoot) {
              watchRoot(root.shadowRoot);
              scan(root.shadowRoot);
            }
            if (!root.querySelectorAll) return;
            var nodes = root.querySelectorAll('*');
            for (var i = 0; i < nodes.length; i++) {
              var el = nodes[i];
              if (isScrollable(el)) remember(el);
              if (el.shadowRoot) {
                watchRoot(el.shadowRoot);
                scan(el.shadowRoot);
              }
            }
          }

          function watchRoot(root) {
            if (observedRoots.has(root)) return;
            observedRoots.add(root);
            observer.observe(root, { childList: true, subtree: true });
          }

          function onMutations(mutations) {
            if (!frozen) return;
            for (var i = 0; i < mutations.length; i++) {
              for (var j = 0; j < mutations[i].addedNodes.length; j++) {
                scan(mutations[i].addedNodes[j]);
              }
            }
            holdPosition();
          }

          function capturePositions() {
            positions.forEach(function (position, el) {
              if (!el.isConnected) return;
              position.top = el.scrollTop;
              position.left = el.scrollLeft;
            });
          }

          function holdPosition() {
            if (manualScrolling) capturePositions();
            else restore();
          }

          function restore() {
            if (!frozen || restoring) return;
            restoring = true;
            positions.forEach(function (position, el) {
              if (!el.isConnected) return;
              if (el.scrollTop !== position.top) el.scrollTop = position.top;
              if (el.scrollLeft !== position.left) el.scrollLeft = position.left;
            });
            restoring = false;
          }

          function clearFreezeWatchdog() {
            if (freezeWatchdog !== null) {
              clearTimeout(freezeWatchdog);
              freezeWatchdog = null;
            }
          }

          function scheduleFreezeWatchdog() {
            clearFreezeWatchdog();
            freezeWatchdog = setTimeout(function () {
              freezeWatchdog = null;
              if (frozen && !isGenerating()) release();
            }, 2000);
          }

          function freeze() {
            positions.clear();
            frozen = true;
            manualScrolling = false;
            if (manualScrollTimer !== null) {
              clearTimeout(manualScrollTimer);
              manualScrollTimer = null;
            }
            trackedGenerationRequest = false;
            generationRequestCompletedAt = 0;
            scan(document.documentElement);
            restore();
            scheduleFreezeWatchdog();
          }

          function freezeIfNeeded() {
            if (!frozen) freeze();
          }

          function release() {
            frozen = false;
            manualScrolling = false;
            if (manualScrollTimer !== null) {
              clearTimeout(manualScrollTimer);
              manualScrollTimer = null;
            }
            clearFreezeWatchdog();
            positions.clear();
          }

          function endManualScroll() {
            manualScrolling = false;
            manualScrollTimer = null;
            restore();
          }

          function scheduleManualScrollEnd() {
            if (manualScrollTimer !== null) clearTimeout(manualScrollTimer);
            manualScrollTimer = setTimeout(endManualScroll, 180);
          }

          function hasGeneratingIndicator() {
            var roots = [document];
            var visited = new WeakSet();
            while (roots.length > 0) {
              var root = roots.pop();
              if (!root || visited.has(root)) continue;
              visited.add(root);
              var buttons = root.querySelectorAll('button, [role="button"]');
              for (var i = 0; i < buttons.length; i++) {
                var label = (
                  (buttons[i].getAttribute('aria-label') || '') + ' ' +
                  (buttons[i].textContent || '')
                ).trim().toLowerCase();
                if (label === 'stop' || label.indexOf('stop generating') === 0) return true;
              }
              if (root.querySelector('[aria-busy="true"]')) return true;
              var nodes = root.querySelectorAll('*');
              for (var j = 0; j < nodes.length; j++) {
                if (nodes[j].shadowRoot) roots.push(nodes[j].shadowRoot);
              }
            }
            return false;
          }

          function hasGeneratingIndicatorCached() {
            var now = Date.now();
            if (now - generatingIndicatorCheckedAt >= 250) {
              generatingIndicatorCache = hasGeneratingIndicator();
              generatingIndicatorCheckedAt = now;
            }
            return generatingIndicatorCache;
          }

          function isGenerating() {
            if (activeGenerationRequests > 0 &&
                Date.now() - generationRequestStartedAt < 10000) return true;
            if (activeGenerationRequests > 0) {
              if (hasGeneratingIndicatorCached()) return true;
              activeGenerationRequests = 0;
              generationRequestStartedAt = 0;
              generationRequestCompletedAt = Date.now();
              return false;
            }
            if (trackedGenerationRequest) {
              return Date.now() - generationRequestCompletedAt < 400;
            }
            return hasGeneratingIndicatorCached();
          }

          function startGenerationRequest() {
            if (activeGenerationRequests === 0) generationRequestStartedAt = Date.now();
            activeGenerationRequests++;
            freezeIfNeeded();
            clearFreezeWatchdog();
            trackedGenerationRequest = true;
            generationRequestCompletedAt = 0;
            generatingIndicatorCheckedAt = 0;
          }

          function finishGenerationRequest() {
            activeGenerationRequests = Math.max(0, activeGenerationRequests - 1);
            if (activeGenerationRequests === 0) {
              generationRequestStartedAt = 0;
              generationRequestCompletedAt = Date.now();
              generatingIndicatorCheckedAt = 0;
            }
          }

          function observeFetchResponse(response) {
            try {
              var body = response.clone().body;
              if (!body) {
                finishGenerationRequest();
                return;
              }
              var reader = body.getReader();
              function readNext() {
                reader.read().then(function (result) {
                  if (result.done) finishGenerationRequest();
                  else readNext();
                }).catch(finishGenerationRequest);
              }
              readNext();
            } catch (e) {
              finishGenerationRequest();
            }
          }

          function onManualScroll() {
            if (!frozen) return;
            if (isGenerating()) {
              manualScrolling = true;
              scheduleManualScrollEnd();
              return;
            }
            release();
          }

          function onScroll() {
            if (!frozen || restoring) return;
            if (manualScrolling) {
              capturePositions();
              scheduleManualScrollEnd();
              return;
            }
            restore();
          }

          function installScrollGuard() {
            if (typeof Element !== 'undefined' && Element.prototype) {
              ['scrollTo', 'scrollBy', 'scrollIntoView'].forEach(function (name) {
                var original = Element.prototype[name];
                if (typeof original !== 'function') return;
                Element.prototype[name] = function () {
                  if (frozen && !restoring) return;
                  return original.apply(this, arguments);
                };
              });
              ['scrollTop', 'scrollLeft'].forEach(function (name) {
                var descriptor = Object.getOwnPropertyDescriptor(Element.prototype, name);
                if (!descriptor || !descriptor.set || !descriptor.get || !descriptor.configurable) return;
                var originalGet = descriptor.get;
                var originalSet = descriptor.set;
                Object.defineProperty(Element.prototype, name, {
                  configurable: true,
                  enumerable: descriptor.enumerable,
                  get: function () { return originalGet.call(this); },
                  set: function (value) {
                    if (frozen && !restoring && positions.has(this)) return;
                    originalSet.call(this, value);
                  }
                });
              });
            }
            ['scrollTo', 'scrollBy'].forEach(function (name) {
              var original = window[name];
              if (typeof original !== 'function') return;
              window[name] = function () {
                if (frozen && !restoring) return;
                return original.apply(window, arguments);
              };
            });
          }

          function composedPath(event) {
            return event.composedPath ? event.composedPath() : [event.target];
          }

          function labelFor(el) {
            if (!el || !el.getAttribute) return '';
            return [
              el.getAttribute('aria-label'),
              el.getAttribute('title'),
              el.getAttribute('data-tooltip'),
              el.textContent
            ].join(' ').toLowerCase();
          }

          function isSubmit(event) {
            var path = composedPath(event);
            for (var i = 0; i < path.length; i++) {
              var el = path[i];
              var tag = el && el.tagName ? el.tagName.toLowerCase() : '';
              var role = el && el.getAttribute ? el.getAttribute('role') : '';
              if ((tag === 'button' || role === 'button') &&
                  /\brun\b|\bsend\b|submit|generate/.test(labelFor(el))) return true;
            }
            return false;
          }

          function isPromptEditor(event) {
            var path = composedPath(event);
            for (var i = 0; i < path.length; i++) {
              var el = path[i];
              var tag = el && el.tagName ? el.tagName.toLowerCase() : '';
              var role = el && el.getAttribute ? el.getAttribute('role') : '';
              if (tag === 'textarea' || tag === 'input' || role === 'textbox' ||
                  (el && el.isContentEditable)) return true;
            }
            return false;
          }

          document.addEventListener('pointerdown', function (event) {
            if (isSubmit(event)) freeze();
          }, true);
          document.addEventListener('click', function (event) {
            if (isSubmit(event)) freeze();
          }, true);
          document.addEventListener('submit', freeze, true);
          document.addEventListener('keydown', function (event) {
            if (event.key === 'Enter' && !event.shiftKey && isPromptEditor(event)) freeze();
          }, true);

          function isGenerateRequest(url) {
            url = String(url || '');
            return !/BidiGenerateContent/i.test(url) && /GenerateContent\b/i.test(url);
          }
          var originalFetch = window.fetch;
          if (originalFetch) {
            window.fetch = function (input) {
              var url = typeof input === 'string' ? input : ((input && input.url) || '');
              if (!isGenerateRequest(url)) return originalFetch.apply(this, arguments);
              startGenerationRequest();
              try {
                return originalFetch.apply(this, arguments).then(function (response) {
                  observeFetchResponse(response);
                  return response;
                }, function (error) {
                  finishGenerationRequest();
                  throw error;
                });
              } catch (error) {
                finishGenerationRequest();
                throw error;
              }
            };
          }
          var originalOpen = XMLHttpRequest.prototype.open;
          var originalSend = XMLHttpRequest.prototype.send;
          XMLHttpRequest.prototype.open = function (method, url) {
            this.__aiStudioScrollAnchorUrl = String(url || '');
            return originalOpen.apply(this, arguments);
          };
          XMLHttpRequest.prototype.send = function () {
            if (!isGenerateRequest(this.__aiStudioScrollAnchorUrl)) {
              return originalSend.apply(this, arguments);
            }
            startGenerationRequest();
            var xhr = this;
            var finished = false;
            function finish() {
              if (finished) return;
              finished = true;
              finishGenerationRequest();
            }
            xhr.addEventListener('loadend', finish, { once: true });
            try {
              return originalSend.apply(this, arguments);
            } catch (error) {
              finish();
              throw error;
            }
          };

          document.addEventListener('scroll', onScroll, true);
          ['touchmove', 'wheel'].forEach(function (type) {
            document.addEventListener(type, onManualScroll, { passive: true, capture: true });
          });
          document.addEventListener('keydown', function (event) {
            if (['PageDown', 'PageUp', 'End', 'Home', 'ArrowDown', 'ArrowUp', ' '].indexOf(event.key) < 0) return;
            if (isPromptEditor(event)) return;
            onManualScroll();
          }, true);

          watchRoot(document.documentElement);
          installScrollGuard();
        })();
    """.trimIndent()
}
