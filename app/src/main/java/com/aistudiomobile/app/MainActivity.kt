package com.aistudiomobile.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.media.MediaScannerConnection
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Base64
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.ViewStub
import android.view.Window
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.JsResult
import android.webkit.MimeTypeMap
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.webkit.WebViewOutcomeReceiver
import androidx.webkit.WebViewStartUpConfig
import androidx.webkit.WebViewStartUpResult
import androidx.webkit.WebViewStartupException
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.snackbar.Snackbar
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private companion object {
        const val TAG = "AIStudioMobile"
        const val HOME_URL = "https://aistudio.google.com/"
        const val SPLASH_TIMEOUT_MS = 1_100L
        const val WEB_STATE = "ai_studio_web_state"
        // WebView startup and cookie persistence outlive any one Activity. Keep them off the download queue.
        val webWorker = Executors.newSingleThreadExecutor()
        val INTERNAL_HOSTS = setOf(
            "aistudio.google.com",
            "accounts.google.com",
            "accounts.youtube.com",
            "myaccount.google.com",
            "drive.google.com",
            "docs.google.com",
            "apis.google.com",
            "support.google.com",
            "gemini.google.com",
            "ai.google.dev",
            "developers.google.com",
            "notebooklm.google.com"
        )
        val INTERNAL_SUFFIXES = listOf(
            ".google.com",
            ".googleapis.com",
            ".gstatic.com",
            ".googleusercontent.com",
            ".google.dev"
        )

        /**
         * AI Studio can cache a bad per-page access token: GenerateContent then answers
         * 403 "permission denied" even though the same account and prompt work on a
         * fresh page. Watch GenerateContent, hide the site's error toast, and reload
         * once to mint a new token. A three-minute guard prevents a reload loop.
         */
        val SESSION_RECOVERY_SCRIPT = """
            (function () {
              if (window.top !== window) return;
              var pageHost = location.hostname || '';
              if (pageHost !== 'aistudio.google.com' && !/(^|\.)aistudio\.google\.com$/.test(pageHost)) return;

              var bridge = window.AndroidBridge;
              function log(message) {
                try {
                  if (bridge && typeof bridge.scrollDiag === 'function') {
                    bridge.scrollDiag('[recovery] ' + String(message).slice(0, 400));
                  }
                } catch (e) {}
              }

              var GUARD_KEY = 'aiStudioSessionRecoveryAt';
              var GUARD_MS = 180000;
              var recovering = false;

              function isGenerate(url) {
                url = String(url || '');
                if (/BidiGenerateContent/i.test(url)) return false;
                return /GenerateContent\b/i.test(url);
              }
              function isRegion(text) {
                return !!text && text.indexOf('Region not supported') >= 0;
              }
              function bodyText(xhr) {
                try {
                  if (typeof xhr.responseText === 'string' && xhr.responseText) return xhr.responseText;
                } catch (e) {}
                try {
                  if (xhr.response != null && xhr.responseType === 'json') return JSON.stringify(xhr.response);
                } catch (e) {}
                return '';
              }

              /* ---------------- failure / permission notice ---------------- */

              var DENIED = /check your account permissions|permission denied|failed to generate content|quota|usage limit/i;
              var TOASTISH = /(permission|toast|snack|banner|alert|nudge|dialog|overlay|gate|upsell|promo)/i;
              // Keep this narrow: broad class matches can hit large app containers and
              // blank the whole page. Only hide known AI Studio notice components.
              var CANDIDATES = 'ms-drive-permission-nudge,ms-payment-gate-view';

              var noticeAllowed = null;
              var noticeAllowedAt = 0;
              var noticeLogs = 0;
              function note(message) {
                if (noticeLogs >= 8) return;
                noticeLogs += 1;
                log(message);
              }

              function nodeLabel(node) {
                var name = '';
                try {
                  name = String(node.tagName || '').toLowerCase() + '#' + (node.id || '') +
                    '.' + (typeof node.className === 'string' ? node.className : '');
                } catch (e) {}
                return name.slice(0, 120);
              }
              function overlayText(node) {
                var name = '';
                try {
                  name = String(node.tagName || '').toLowerCase() + ' ' + (node.id || '') + ' ' +
                    (typeof node.className === 'string' ? node.className : '');
                } catch (e) {}
                if (!TOASTISH.test(name)) return null;
                var text = '';
                try { text = node.textContent || ''; } catch (e) { return null; }
                if (text.length > 700) return null;
                if (!DENIED.test(text)) return null;
                return text;
              }
              function hasOverlayAncestor(node) {
                var cur = node.parentElement;
                var hops = 0;
                while (cur && cur !== document.body && hops < 20) {
                  if (overlayText(cur) !== null) return true;
                  cur = cur.parentElement;
                  hops++;
                }
                return false;
              }
              function isSafeToHide(node) {
                try {
                  var r = node.getBoundingClientRect();
                  var vw = window.innerWidth || document.documentElement.clientWidth || 0;
                  var vh = window.innerHeight || document.documentElement.clientHeight || 0;
                  if (!r || r.width <= 0 || r.height <= 0) return false;
                  // Never hide page-sized / large containers; only small overlays/banners.
                  if (vw > 0 && vh > 0) {
                    if (r.width > vw * 0.92 && r.height > vh * 0.45) return false;
                    if (r.width > vw * 0.8 && r.height > vh * 0.6) return false;
                  }
                } catch (e) {}
                return true;
              }
              function scanNotice() {
                if (!document.body) return;
                var nodes = null;
                try {
                  nodes = document.body.querySelectorAll(CANDIDATES);
                } catch (e) {
                  return;
                }
                for (var i = 0; i < nodes.length && i < 200; i++) {
                  var node = nodes[i];
                  if (overlayText(node) === null) continue;
                  if (hasOverlayAncestor(node)) continue;
                  if (noticeAllowed === null) {
                    noticeAllowed = node;
                    noticeAllowedAt = Date.now();
                    note('notice shown ' + nodeLabel(node));
                    continue;
                  }
                  if (node === noticeAllowed && Date.now() - noticeAllowedAt < 15000) continue;
                  if (!isSafeToHide(node)) {
                    note('notice skip-large ' + nodeLabel(node));
                    continue;
                  }
                  try {
                    if (node.style.display !== 'none') {
                      node.style.display = 'none';
                      note('notice hidden ' + nodeLabel(node));
                    }
                  } catch (e) {}
                }
              }
              var scanTimer = 0;
              function scheduleNoticeScan() {
                if (scanTimer) return;
                scanTimer = setTimeout(function () {
                  scanTimer = 0;
                  scanNotice();
                }, 500);
              }
              function startNoticeWatch() {
                try {
                  if (window.MutationObserver && document.documentElement) {
                    var observer = new MutationObserver(scheduleNoticeScan);
                    observer.observe(document.documentElement, { childList: true, subtree: true });
                  }
                } catch (e) {}
                setInterval(scanNotice, 1500);
                scanNotice();
                log('notice watch ready');
              }
              if (document.readyState === 'loading') {
                document.addEventListener('DOMContentLoaded', startNoticeWatch, true);
              } else {
                startNoticeWatch();
              }

              /* ---------------- session recovery ---------------- */

              function recover() {
                if (recovering) return;
                var now = Date.now();
                var last = 0;
                try { last = parseInt(sessionStorage.getItem(GUARD_KEY) || '0', 10) || 0; } catch (e) {}
                if (now - last < GUARD_MS) return;
                recovering = true;
                try { sessionStorage.setItem(GUARD_KEY, String(now)); } catch (e) {}
                log('session recover');
                try { location.reload(); } catch (e) {}
              }
              function inspect(xhr) {
                if (xhr.status !== 403) return;
                var text = bodyText(xhr);
                if (isRegion(text)) return;
                if (/failed to generate content/i.test(text)) return;
                recover();
              }

              var originalOpen = XMLHttpRequest.prototype.open;
              var originalSend = XMLHttpRequest.prototype.send;
              XMLHttpRequest.prototype.open = function (method, url) {
                try { this.__aiStudioUrl = String(url || ''); } catch (e) {}
                return originalOpen.apply(this, arguments);
              };
              XMLHttpRequest.prototype.send = function () {
                try {
                  var url = '';
                  try { url = this.__aiStudioUrl || ''; } catch (e) {}
                  if (isGenerate(url)) {
                    var xhr = this;
                    xhr.addEventListener('loadend', function () {
                      try { inspect(xhr); } catch (e) {}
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
                        if (isRegion(text)) return;
                        if (/failed to generate content/i.test(text)) return;
                        recover();
                      }).catch(function () {});
                    }).catch(function () {});
                  }
                  return promise;
                };
              }
            })();

        """.trimIndent()

    }

    private lateinit var root: View
    private lateinit var webContainer: FrameLayout
    private lateinit var progress: LinearProgressIndicator
    private var offlineView: View? = null
    private lateinit var webView: WebView
    private var pendingWebState: Bundle? = null

    private var popupDialog: Dialog? = null
    private var popupWebView: WebView? = null
    private var popupProgress: LinearProgressIndicator? = null
    private var isDismissingPopup = false

    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private val pendingCaptures = mutableListOf<Pair<Uri, File>>()
    private var pendingPermissionRequest: PermissionRequest? = null
    private var pendingLegacyDownload: PendingDownload? = null

    private var sessionKeepAwake = false
    private var currentUrl = HOME_URL
    private var lastBackPress = 0L
    private var launchContentReady = false
    private var regionBlocked = false

    private val ioExecutor = Executors.newSingleThreadExecutor()

    private val mobileUserAgent: String by lazy {
        try {
            WebSettings.getDefaultUserAgent(this)
                .replace(Regex(";\\s*wv"), "")
                .replace(" Version/4.0", "")
                .trim()
        } catch (t: Throwable) {
            "Mozilla/5.0 (Linux; Android ${Build.VERSION.RELEASE}) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        }
    }

    private data class PendingDownload(val name: String, val mime: String, val data: ByteArray)

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val request = pendingPermissionRequest
            pendingPermissionRequest = null
            if (request == null) return@registerForActivityResult
            val grantedResources = request.resources.filter { resource ->
                when (resource) {
                    PermissionRequest.RESOURCE_AUDIO_CAPTURE ->
                        result[Manifest.permission.RECORD_AUDIO] == true || hasPermission(Manifest.permission.RECORD_AUDIO)
                    PermissionRequest.RESOURCE_VIDEO_CAPTURE ->
                        result[Manifest.permission.CAMERA] == true || hasPermission(Manifest.permission.CAMERA)
                    else -> false
                }
            }.toTypedArray()
            if (grantedResources.isNotEmpty()) {
                request.grant(grantedResources)
                sessionKeepAwake = true
                applyKeepAwake()
            } else {
                request.deny()
            }
            if (result.isNotEmpty() && result.values.any { !it }) {
                Snackbar.make(root, R.string.permission_denied, Snackbar.LENGTH_LONG)
                    .setAction(R.string.settings) { openAppSettings() }
                    .show()
            }
        }

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = fileChooserCallback
            fileChooserCallback = null
            if (callback == null) {
                pendingCaptures.clear()
                return@registerForActivityResult
            }
            val uris = mutableListOf<Uri>()
            if (result.resultCode == Activity.RESULT_OK) {
                val data = result.data
                val clip = data?.clipData
                if (clip != null) {
                    for (index in 0 until clip.itemCount) {
                        clip.getItemAt(index)?.uri?.let { uri ->
                            if (!uris.contains(uri)) uris.add(uri)
                        }
                    }
                }
                data?.data?.let { uri ->
                    if (!uris.contains(uri)) uris.add(uri)
                }
                if (uris.isEmpty()) {
                    pendingCaptures.firstOrNull { it.second.length() > 0L }?.let { uris.add(it.first) }
                }
            }
            callback.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
            pendingCaptures.clear()
        }

    private val legacyStorageLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val pending = pendingLegacyDownload
            pendingLegacyDownload = null
            if (pending != null) {
                if (granted) {
                    ioExecutor.execute { performWrite(pending) }
                } else {
                    toast(R.string.download_failed)
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        val splashDeadline = SystemClock.uptimeMillis() + SPLASH_TIMEOUT_MS
        super.onCreate(savedInstanceState)
        // Older builds stored WebView history directly in the Activity bundle.
        pendingWebState = savedInstanceState?.getBundle(WEB_STATE) ?: savedInstanceState
        startWebEngine()
        splashScreen.setKeepOnScreenCondition {
            !launchContentReady && SystemClock.uptimeMillis() < splashDeadline
        }
        splashScreen.setOnExitAnimationListener { splash ->
            splash.view.animate()
                .alpha(0f)
                .setDuration(200L)
                .setInterpolator(PathInterpolator(0.4f, 0f, 0.2f, 1f))
                .withEndAction { splash.remove() }
                .start()
        }
        setContentView(R.layout.activity_main)

        root = findViewById(R.id.root)
        webContainer = findViewById(R.id.webContainer)
        progress = findViewById(R.id.progress)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = ContextCompat.getColor(this, R.color.bg)
        window.navigationBarColor = ContextCompat.getColor(this, R.color.bg)
        WindowInsetsControllerCompat(window, root).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }
        ViewCompat.requestApplyInsets(root)

        setupBackHandler()
    }

    private fun startWebEngine() {
        WebViewCompat.startUpWebView(
            applicationContext,
            WebViewStartUpConfig.Builder(webWorker).build(),
            object : WebViewOutcomeReceiver<WebViewStartUpResult, WebViewStartupException> {
                override fun onResult(result: WebViewStartUpResult) {
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        if (pendingWebState == null) preconnectHome()
                        setupWebView()
                        val restored = pendingWebState?.let(webView::restoreState)
                        pendingWebState = null
                        if (restored == null) {
                            webView.loadUrl(HOME_URL)
                        } else {
                            progress.isVisible = false
                            launchContentReady = true
                        }
                    }
                }

                override fun onError(error: WebViewStartupException) {
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        Log.w(TAG, "WebView startup failed", error)
                        showOffline(R.string.webview_start_title, R.string.webview_start_message)
                    }
                }
            }
        )
    }

    @androidx.annotation.OptIn(Profile.ExperimentalPreconnect::class)
    private fun preconnectHome() {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.PRECONNECT) &&
            WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        ) {
            // Use Chromium's own connection pool and the existing signed-in profile.
            try {
                ProfileStore.getInstance().getOrCreateProfile(Profile.DEFAULT_PROFILE_NAME).preconnect(HOME_URL)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Preconnect unavailable; continuing with normal navigation", e)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        webView = buildMainWebView()
        webContainer.addView(
            webView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
    }

    private fun buildMainWebView(): WebView {
        val view = WebView(this)
        applyCommonSettings(view)
        installSessionRecovery(view)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.BACK_FORWARD_CACHE)) {
            WebSettingsCompat.setBackForwardCacheEnabled(view.settings, true)
        }

        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                webView: WebView,
                request: WebResourceRequest
            ): Boolean = handleUrl(request.url)

            override fun onReceivedHttpError(
                webView: WebView,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse
            ) {
                val url = request.url?.toString() ?: return
                if (!url.contains(".clients6.google.com")) return
                if (errorResponse.statusCode != 403) return
                val body = readSmallBody(errorResponse)
                ScrollDiag.log(this@MainActivity, "[web] http403 $url body=${body?.take(180)}")
                if (body != null && body.contains("Region not supported")) onRegionBlocked()
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (!progress.isIndeterminate) progress.progress = 0
                progress.isVisible = true
                if (isRegionPage(url)) {
                    onRegionBlocked()
                } else {
                    hideOffline()
                    regionBlocked = false
                    if (url != null) currentUrl = url
                }
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                launchContentReady = true
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                progress.isVisible = false
                launchContentReady = true
                if (isRegionPage(url)) {
                    onRegionBlocked()
                } else {
                    regionBlocked = false
                    if (url != null) currentUrl = url
                }
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (!request.isForMainFrame) return
                progress.isVisible = false
                if (!isOnline()) {
                    showOffline(R.string.offline_title, R.string.offline_message)
                } else {
                    showOffline(R.string.error_title, R.string.error_message)
                }
                Log.w(TAG, "Main frame error: ${error.errorCode} ${error.description}")
            }

            override fun onRenderProcessGone(
                view: WebView,
                detail: RenderProcessGoneDetail
            ): Boolean {
                if (view !== webView) return true
                recoverFromRendererCrash()
                return true
            }

            override fun doUpdateVisitedHistory(
                view: WebView?,
                url: String?,
                isReload: Boolean
            ) {
                if (url != null) currentUrl = url
            }
        }

        view.webChromeClient = buildChromeClient(
            popup = false,
            popupBar = null,
            popupTitle = null
        )
        view.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            handleDownload(url, userAgent, contentDisposition, mimeType)
        }
        view.addJavascriptInterface(WebBridge(), "AndroidBridge")
        return view
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun applyCommonSettings(view: WebView) {
        view.setBackgroundColor(ContextCompat.getColor(this, R.color.bg))
        val settings = view.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.setSupportMultipleWindows(true)
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.loadsImagesAutomatically = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.allowFileAccess = false
        settings.allowContentAccess = true
        settings.setGeolocationEnabled(true)
        settings.setSupportZoom(true)
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.setSaveFormData(false)
        settings.defaultTextEncodingName = "UTF-8"
        settings.textZoom = 100
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = false
        settings.userAgentString = mobileUserAgent
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, true)
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(view, true)
        }
    }

    /** AI Studio redirects blocked regions here instead of showing the playground. */
    private fun isRegionPage(url: String?): Boolean =
        url != null && url.startsWith("https://aistudio.google.com/docs/available-regions")

    /**
     * Google answers AI Studio calls from an unsupported country with gRPC status 7
     * and the body "[7,\"Region not supported.\"]". That is a geo restriction on the
     * network, not an account or app problem, and no client-side change can bypass it.
     */
    private fun readSmallBody(response: WebResourceResponse): String? {
        if (response.statusCode != 403) return null
        return try {
            response.data?.let { stream ->
                val buffer = ByteArray(2048)
                var total = 0
                while (total < buffer.size) {
                    val read = stream.read(buffer, total, buffer.size - total)
                    if (read <= 0) break
                    total += read
                }
                String(buffer, 0, total, Charsets.UTF_8)
            }
        } catch (t: Throwable) {
            null
        }
    }

    private fun installSessionRecovery(view: WebView) {
        installDocumentScript(view, SESSION_RECOVERY_SCRIPT, "Session recovery")
    }

    private fun installDocumentScript(view: WebView, script: String, label: String) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        try {
            WebViewCompat.addDocumentStartJavaScript(view, script, setOf("https://aistudio.google.com"))
        } catch (t: Throwable) {
            Log.w(TAG, "$label script unavailable", t)
        }
    }

    private fun onRegionBlocked() {
        if (!::webView.isInitialized) return
        if (!regionBlocked) {
            regionBlocked = true
            currentUrl = HOME_URL
            ScrollDiag.log(this, "[web] region-blocked -> show offline")
            try {
                webView.stopLoading()
            } catch (t: Throwable) {
                Log.w(TAG, "Unable to stop blocked navigation", t)
            }
        }
        showOffline(R.string.region_title, R.string.region_message)
    }

    private fun buildChromeClient(
        popup: Boolean,
        popupBar: LinearProgressIndicator?,
        popupTitle: TextView?
    ): WebChromeClient = object : WebChromeClient() {

        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            val bar = if (popup) popupBar ?: return else progress
            bar.isVisible = newProgress < 100 && (popup || offlineView?.isVisible != true)
            if (bar.isVisible) bar.setProgressCompat(newProgress, false)
        }

        override fun onReceivedTitle(view: WebView?, title: String?) {
            if (popup && popupTitle != null) {
                popupTitle.text = title?.takeIf { it.isNotBlank() } ?: getString(R.string.popup_title)
            }
        }

        override fun onCreateWindow(
            view: WebView?,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message
        ): Boolean = openPopup(resultMsg)

        override fun onCloseWindow(window: WebView) {
            dismissPopup()
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            handleWebPermissionRequest(request)
        }

        override fun onShowFileChooser(
            webView: WebView?,
            filePathCallback: ValueCallback<Array<Uri>>?,
            fileChooserParams: FileChooserParams?
        ): Boolean = launchFileChooser(filePathCallback, fileChooserParams)

        override fun onGeolocationPermissionsShowPrompt(
            origin: String?,
            callback: GeolocationPermissions.Callback?
        ) {
            val granted = hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
            callback?.invoke(origin, granted, false)
        }

        override fun onJsAlert(
            view: WebView?,
            url: String?,
            message: String?,
            result: JsResult?
        ): Boolean {
            val text = message ?: ""
            if (Regex("(?i)permission denied|check your account permissions|" +
                    "failed to generate content|quota|usage limit").containsMatchIn(text)) {
                Log.w(TAG, "Suppressed account notice: $text")
                result?.confirm()
                return true
            }
            AlertDialog.Builder(this@MainActivity)
                .setMessage(message)
                .setCancelable(false)
                .setPositiveButton(android.R.string.ok) { _, _ -> result?.confirm() }
                .setOnCancelListener { result?.cancel() }
                .show()
            return true
        }

        override fun onJsConfirm(
            view: WebView?,
            url: String?,
            message: String?,
            result: JsResult?
        ): Boolean {
            AlertDialog.Builder(this@MainActivity)
                .setMessage(message)
                .setCancelable(false)
                .setPositiveButton(android.R.string.ok) { _, _ -> result?.confirm() }
                .setNegativeButton(android.R.string.cancel) { _, _ -> result?.cancel() }
                .setOnCancelListener { result?.cancel() }
                .show()
            return true
        }

        override fun onConsoleMessage(consoleMessage: android.webkit.ConsoleMessage?): Boolean {
            if (consoleMessage != null && Log.isLoggable(TAG, Log.DEBUG)) {
                Log.d(TAG, "[web] ${consoleMessage.message()} (${consoleMessage.sourceId()}:${consoleMessage.lineNumber()})")
            }
            return true
        }
    }

    private fun isInternalHost(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        val normalized = host.lowercase()
        if (INTERNAL_HOSTS.contains(normalized)) return true
        return INTERNAL_SUFFIXES.any { normalized.endsWith(it) }
    }

    private fun handleUrl(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase()
        if (scheme == null || scheme == "http" || scheme == "https") {
            if (scheme == "https" && isInternalHost(uri.host)) return false
            if (scheme == "http" && isInternalHost(uri.host)) return false
            openExternal(uri)
            return true
        }
        return when (scheme) {
            "intent" -> {
                try {
                    val intent = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME)
                    intent.component = null
                    intent.selector = null
                    intent.addCategory(Intent.CATEGORY_BROWSABLE)
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    val resolved = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                    if (resolved != null) {
                        startActivity(intent)
                    } else {
                        val fallback = intent.getStringExtra("browser_fallback_url")
                        if (!fallback.isNullOrBlank()) openExternal(Uri.parse(fallback))
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Blocked intent URL", t)
                }
                true
            }
            "mailto", "tel", "sms", "geo", "market", "whatsapp" -> {
                openExternal(uri)
                true
            }
            "about", "javascript", "blob", "data", "file", "content" -> false
            else -> {
                openExternal(uri)
                true
            }
        }
    }

    private fun openExternal(uri: Uri) {
        try {
            CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
                .launchUrl(this, uri)
        } catch (t: ActivityNotFoundException) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, uri))
            } catch (t2: Throwable) {
                toast(R.string.no_browser)
            }
        } catch (t: Throwable) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, uri))
            } catch (t2: Throwable) {
                toast(R.string.no_browser)
            }
        }
    }

    private fun openAppSettings() {
        try {
            val intent = Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null)
            )
            startActivity(intent)
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to open app settings", t)
        }
    }

    private fun openPopup(resultMsg: Message): Boolean {
        val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
        dismissPopup()

        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_popup_webview)
        dialog.setCanceledOnTouchOutside(false)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.5f)
        }

        val container = dialog.findViewById<FrameLayout>(R.id.popupContainer)
        val titleView = dialog.findViewById<TextView>(R.id.popupTitle)
        val closeButton = dialog.findViewById<ImageButton>(R.id.popupClose)
        val bar = dialog.findViewById<LinearProgressIndicator>(R.id.popupProgress)
        if (container == null || titleView == null || closeButton == null || bar == null) {
            dialog.dismiss()
            return false
        }

        val popup = WebView(this)
        applyCommonSettings(popup)
        popup.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                webView: WebView,
                request: WebResourceRequest
            ): Boolean = handleUrl(request.url)

            override fun onPageFinished(view: WebView?, url: String?) {
                bar.isVisible = false
                if (url != null) currentUrl = url
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (request.isForMainFrame) bar.isVisible = false
            }

            override fun onRenderProcessGone(
                view: WebView,
                detail: RenderProcessGoneDetail
            ): Boolean {
                dismissPopup()
                return true
            }
        }
        popup.webChromeClient = buildChromeClient(
            popup = true,
            popupBar = bar,
            popupTitle = titleView
        )
        popup.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            handleDownload(url, userAgent, contentDisposition, mimeType)
        }
        popup.addJavascriptInterface(WebBridge(), "AndroidBridge")

        container.addView(
            popup,
            0, // Keep the progress indicator above the page without resizing its viewport.
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        closeButton.setOnClickListener { dismissPopup() }

        popupDialog = dialog
        popupWebView = popup
        popupProgress = bar
        dialog.setOnDismissListener {
            if (popupDialog === dialog) dismissPopup()
        }

        try {
            dialog.show()
        } catch (t: Throwable) {
            Log.e(TAG, "Unable to show popup", t)
            dismissPopup()
            return false
        }
        dialog.window?.setLayout(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT
        )
        dialog.window?.applyRefreshPreference()

        transport.webView = popup
        resultMsg.sendToTarget()
        return true
    }

    private fun dismissPopup() {
        if (isDismissingPopup) return
        isDismissingPopup = true
        val dialog = popupDialog
        val popup = popupWebView
        popupDialog = null
        popupWebView = null
        popupProgress = null
        dialog?.setOnDismissListener(null)
        // Drop stale callbacks tied to the popup's WebView/context.
        fileChooserCallback?.onReceiveValue(null)
        fileChooserCallback = null
        pendingCaptures.clear()
        pendingPermissionRequest?.deny()
        pendingPermissionRequest = null
        try {
            dialog?.dismiss()
        } catch (t: Throwable) {
            Log.w(TAG, "Popup dismiss failed", t)
        }
        if (popup != null) {
            try {
                popup.stopLoading()
                (popup.parent as? ViewGroup)?.removeView(popup)
                popup.destroy()
            } catch (t: Throwable) {
                Log.w(TAG, "Popup cleanup failed", t)
            }
        }
        isDismissingPopup = false
    }

    private fun handleWebPermissionRequest(request: PermissionRequest) {
        val wanted = mutableListOf<String>()
        val grantable = mutableListOf<String>()
        for (resource in request.resources) {
            when (resource) {
                PermissionRequest.RESOURCE_AUDIO_CAPTURE -> {
                    grantable.add(resource)
                    if (!hasPermission(Manifest.permission.RECORD_AUDIO)) {
                        wanted.add(Manifest.permission.RECORD_AUDIO)
                    }
                }
                PermissionRequest.RESOURCE_VIDEO_CAPTURE -> {
                    grantable.add(resource)
                    if (!hasPermission(Manifest.permission.CAMERA)) {
                        wanted.add(Manifest.permission.CAMERA)
                    }
                }
            }
        }
        if (grantable.isEmpty()) {
            request.deny()
            return
        }
        if (wanted.isEmpty()) {
            request.grant(grantable.toTypedArray())
            sessionKeepAwake = true
            applyKeepAwake()
        } else {
            if (pendingPermissionRequest != null) {
                // Avoid misrouting a single launcher result to a different request.
                request.deny()
                return
            }
            pendingPermissionRequest = request
            permissionLauncher.launch(wanted.toTypedArray())
        }
    }

    private fun launchFileChooser(
        callback: ValueCallback<Array<Uri>>?,
        params: WebChromeClient.FileChooserParams?
    ): Boolean {
        if (callback == null) return false
        if (fileChooserCallback != null) {
            // Avoid misrouting a single launcher result to the wrong callback.
            callback.onReceiveValue(null)
            return true
        }
        fileChooserCallback = callback
        pendingCaptures.clear()

        val accepts = params?.acceptTypes
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()
        val multiple = params?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE

        val content = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (accepts.size == 1 && !accepts[0].contains(',')) accepts[0] else "*/*"
            if (accepts.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, accepts.toTypedArray())
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
        }
        val chooser = Intent.createChooser(content, getString(R.string.choose_file))

        val cameraIntents = mutableListOf<Intent>()
        val wantsImage = accepts.isEmpty() || accepts.any { it.startsWith("image/") || it == "image/*" || it == "*/*" }
        val wantsVideo = accepts.isEmpty() || accepts.any { it.startsWith("video/") || it == "video/*" || it == "*/*" }
        if (wantsImage) {
            newCaptureTarget("jpg")?.let { (uri, _) ->
                cameraIntents.add(captureIntent(MediaStore.ACTION_IMAGE_CAPTURE, uri))
            }
        }
        if (wantsVideo) {
            newCaptureTarget("mp4")?.let { (uri, _) ->
                cameraIntents.add(captureIntent(MediaStore.ACTION_VIDEO_CAPTURE, uri))
            }
        }
        if (cameraIntents.isNotEmpty()) {
            chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, cameraIntents.toTypedArray())
        }

        return try {
            fileChooserLauncher.launch(chooser)
            true
        } catch (t: Throwable) {
            Log.e(TAG, "File chooser failed", t)
            fileChooserCallback = null
            pendingCaptures.clear()
            callback.onReceiveValue(null)
            true
        }
    }

    private fun newCaptureTarget(extension: String): Pair<Uri, File>? {
        return try {
            val directory = File(cacheDir, "uploads")
            if (!directory.exists() && !directory.mkdirs()) return null
            val file = File.createTempFile("capture_", ".$extension", directory)
            val uri = FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                file
            )
            pendingCaptures.add(uri to file)
            uri to file
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to create capture target", t)
            null
        }
    }

    private fun captureIntent(action: String, output: Uri): Intent {
        return Intent(action).apply {
            putExtra(MediaStore.EXTRA_OUTPUT, output)
            if (action == MediaStore.ACTION_VIDEO_CAPTURE) {
                putExtra(MediaStore.EXTRA_VIDEO_QUALITY, 1)
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            clipData = ClipData.newRawUri("output", output)
        }
    }

    private fun handleDownload(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?
    ) {
        when {
            url.startsWith("blob:", ignoreCase = true) -> requestBlobExport(url)
            url.startsWith("data:", ignoreCase = true) ->
                saveDataUrl(url, mimeType, contentDisposition)
            url.startsWith("http", ignoreCase = true) ->
                enqueueDownloadManager(url, userAgent, contentDisposition, mimeType)
            else -> openExternal(Uri.parse(url))
        }
    }

    private fun requestBlobExport(blobUrl: String) {
        val target = popupWebView ?: webView
        val script = """
            (function () {
              var url = ${JSONObject.quote(blobUrl)};
              try {
                fetch(url).then(function (response) { return response.blob(); }).then(function (blob) {
                  var reader = new FileReader();
                  reader.onloadend = function () {
                    try {
                      var raw = String(reader.result || '');
                      var index = raw.indexOf(',');
                      if (index < 0) { AndroidBridge.receiveBlobError('empty'); return; }
                      var payload = raw.substring(index + 1);
                      var mime = blob.type || 'application/octet-stream';
                      AndroidBridge.receiveBlob(document.title || 'download', mime, payload);
                    } catch (error) {
                      AndroidBridge.receiveBlobError(String(error));
                    }
                  };
                  reader.onerror = function () { AndroidBridge.receiveBlobError('read'); };
                  reader.readAsDataURL(blob);
                }).catch(function (error) { AndroidBridge.receiveBlobError(String(error)); });
              } catch (error) { AndroidBridge.receiveBlobError(String(error)); }
            })();
        """.trimIndent()
        target.evaluateJavascript(script, null)
    }

    private fun saveDataUrl(url: String, mimeHint: String?, contentDisposition: String?) {
        try {
            ioExecutor.execute {
                try {
                    val commaIndex = url.indexOf(',')
                    if (commaIndex < 0) return@execute
                    val meta = url.substring(5, commaIndex)
                    val isBase64 = meta.contains("base64", ignoreCase = true)
                    val mime = meta.substringBefore(';').ifBlank {
                        mimeHint?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
                    }
                    val payload = url.substring(commaIndex + 1)
                    val bytes = if (isBase64) {
                        Base64.decode(Uri.decode(payload), Base64.DEFAULT)
                    } else {
                        Uri.decode(payload).toByteArray(Charsets.UTF_8)
                    }
                    val name = if (contentDisposition != null) {
                        URLUtil.guessFileName(url, contentDisposition, mime)
                    } else {
                        fileNameFromTitle(null, mime)
                    }
                    writeDownload(name, mime, bytes)
                } catch (t: Throwable) {
                    Log.e(TAG, "Data URL save failed", t)
                    toastOnUi(R.string.download_failed)
                }
            }
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            Log.w(TAG, "Data URL save arrived after teardown", e)
        }
    }

    private fun enqueueDownloadManager(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?
    ) {
        try {
            val name = URLUtil.guessFileName(url, contentDisposition, mimeType)
                .replace(Regex("[^A-Za-z0-9._ -]"), "_")
                .ifBlank { "download" }
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(name)
                mimeType?.takeIf { it.isNotBlank() }?.let { setMimeType(it) }
                setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                )
                setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS,
                    "AI Studio/$name"
                )
                setAllowedOverMetered(true)
                setAllowedOverRoaming(true)
                val cookie = CookieManager.getInstance().getCookie(url)
                if (!cookie.isNullOrBlank() && isInternalHost(Uri.parse(url).host)) {
                    addRequestHeader("Cookie", cookie)
                }
                addRequestHeader("User-Agent", userAgent ?: mobileUserAgent)
            }
            getSystemService(DownloadManager::class.java).enqueue(request)
            toast(R.string.download_started)
        } catch (t: Throwable) {
            Log.e(TAG, "DownloadManager enqueue failed", t)
            openExternal(Uri.parse(url))
        }
    }

    private fun fileNameFromTitle(title: String?, mime: String): String {
        val base = (title ?: "download")
            .replace(Regex("[\\\\/:*?\"<>|\\r\\n\\t]"), "_")
            .trim()
            .take(80)
            .ifBlank { "download" }
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
        val hasExtension = base.substringAfterLast('.', "").let { it.length in 1..5 } &&
            base.contains('.')
        return when {
            hasExtension -> base
            extension != null -> "$base.$extension"
            else -> base
        }
    }

    private fun writeDownload(name: String, mime: String, data: ByteArray) {
        queueDownload(
            PendingDownload(
                name = name,
                mime = mime.ifBlank { "application/octet-stream" },
                data = data
            )
        )
    }

    private fun queueDownload(download: PendingDownload) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            !hasPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        ) {
            pendingLegacyDownload = download
            runOnUiThread {
                legacyStorageLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
            return
        }
        performWrite(download)
    }

    private fun performWrite(download: PendingDownload) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                saveWithMediaStore(download)
            } else {
                saveWithLegacyStorage(download)
            }
            toastOnUi(R.string.download_saved)
        } catch (t: Throwable) {
            Log.e(TAG, "Download save failed", t)
            toastOnUi(R.string.download_failed)
        }
    }

    private fun saveWithMediaStore(download: PendingDownload) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, download.name)
            put(MediaStore.MediaColumns.MIME_TYPE, download.mime)
            put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + "/AI Studio"
            )
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Unable to create MediaStore entry")
        try {
            download.data.inputStream().use { input ->
                resolver.openOutputStream(uri)?.use { stream ->
                    input.copyTo(stream, DEFAULT_BUFFER_SIZE)
                    stream.flush()
                } ?: throw IllegalStateException("Unable to open output stream")
            }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        }
    }

    private fun saveWithLegacyStorage(download: PendingDownload) {
        val directory = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "AI Studio"
        )
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("Unable to create downloads directory")
        }
        val file = File(directory, download.name)
        file.writeBytes(download.data)
        MediaScannerConnection.scanFile(
            this,
            arrayOf(file.absolutePath),
            arrayOf(download.mime),
            null
        )
    }

    private fun setupBackHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (popupDialog?.isShowing == true) {
                    dismissPopup()
                    return
                }
                if (::webView.isInitialized && webView.canGoBack()) {
                    webView.goBack()
                    return
                }
                val now = SystemClock.elapsedRealtime()
                if (now - lastBackPress < 2000L) {
                    finish()
                } else {
                    lastBackPress = now
                    toast(R.string.press_back_again)
                }
            }
        })
    }

    private fun applyKeepAwake() {
        if (sessionKeepAwake) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun retry() {
        hideOffline()
        if (!::webView.isInitialized) {
            progress.isVisible = true
            startWebEngine()
            return
        }
        val blocked = regionBlocked
        regionBlocked = false
        val url = if (blocked) HOME_URL else webView.url
        if (url.isNullOrBlank()) {
            webView.loadUrl(HOME_URL)
        } else if (blocked) {
            webView.loadUrl(url)
        } else {
            webView.reload()
        }
    }

    private fun recoverFromRendererCrash() {
        try {
            webContainer.removeView(webView)
            webView.destroy()
        } catch (t: Throwable) {
            Log.w(TAG, "WebView cleanup after crash failed", t)
        }
        setupWebView()
        showOffline(R.string.crash_title, R.string.crash_message)
    }

    private fun showOffline(@StringRes title: Int, @StringRes message: Int) {
        progress.isVisible = false
        val panel = offlineView ?: findViewById<ViewStub>(R.id.offlineStub).inflate().also {
            offlineView = it
            it.findViewById<Button>(R.id.retryButton).setOnClickListener { retry() }
        }
        panel.findViewById<TextView>(R.id.offlineTitle).setText(title)
        panel.findViewById<TextView>(R.id.offlineMessage).setText(message)
        panel.isVisible = true
        launchContentReady = true
    }

    private fun hideOffline() {
        offlineView?.isVisible = false
    }

    private fun isOnline(): Boolean {
        val manager = getSystemService(ConnectivityManager::class.java)
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun toast(@StringRes message: Int) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun toastOnUi(@StringRes message: Int) {
        runOnUiThread { toast(message) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        val state = if (::webView.isInitialized) {
            Bundle().takeIf { webView.saveState(it) != null }
        } else {
            pendingWebState
        }
        state?.let { outState.putBundle(WEB_STATE, it) }
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        window.applyRefreshPreference()
        popupDialog?.window?.applyRefreshPreference()
        // A region block is decided by the network exit. The user usually leaves the
        // app to switch the VPN region, so reload once they come back.
        if (regionBlocked && ::webView.isInitialized) {
            regionBlocked = false
            currentUrl = HOME_URL
            webView.loadUrl(HOME_URL)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        window.applyRefreshPreference()
        popupDialog?.window?.applyRefreshPreference()
    }

    override fun onPause() {
        if (::webView.isInitialized) webWorker.execute { flushCookies() }
        sessionKeepAwake = false
        applyKeepAwake()
        super.onPause()
    }

    override fun onDestroy() {
        dismissPopup()
        fileChooserCallback?.onReceiveValue(null)
        fileChooserCallback = null
        pendingCaptures.clear()
        pendingPermissionRequest?.deny()
        pendingPermissionRequest = null
        ioExecutor.shutdown()
        if (::webView.isInitialized) {
            try {
                webView.stopLoading()
                (webView.parent as? ViewGroup)?.removeView(webView)
                webView.destroy()
            } catch (t: Throwable) {
                Log.w(TAG, "WebView destroy failed", t)
            }
        }
        super.onDestroy()
    }

    private fun flushCookies() {
        try {
            CookieManager.getInstance().flush()
        } catch (t: Throwable) {
            Log.w(TAG, "Cookie flush failed", t)
        }
    }

    inner class WebBridge {

        @JavascriptInterface
        fun receiveBlob(title: String?, mime: String?, base64: String?) {
            if (base64.isNullOrEmpty()) {
                toastOnUi(R.string.download_failed)
                return
            }
            val resolvedMime = mime?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
            val name = fileNameFromTitle(title, resolvedMime)
            try {
                ioExecutor.execute {
                    try {
                        writeDownload(name, resolvedMime, Base64.decode(base64, Base64.DEFAULT))
                    } catch (t: Throwable) {
                        Log.e(TAG, "Blob save failed", t)
                        toastOnUi(R.string.download_failed)
                    }
                }
            } catch (e: java.util.concurrent.RejectedExecutionException) {
                Log.w(TAG, "Blob export arrived after WebView teardown", e)
            }
        }

        @JavascriptInterface
        fun receiveBlobError(message: String?) {
            Log.w(TAG, "Blob export error: $message")
            toastOnUi(R.string.download_failed)
        }

        @JavascriptInterface
        fun scrollDiag(line: String?) {
            ScrollDiag.log(this@MainActivity, line?.take(900) ?: "")
        }
    }
}
