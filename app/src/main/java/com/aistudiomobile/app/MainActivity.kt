package com.aistudiomobile.app

import android.Manifest
import android.annotation.SuppressLint
import androidx.annotation.RequiresApi
import android.app.Activity
import android.app.Dialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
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
import android.net.http.SslError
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
import android.webkit.JsResult
import android.webkit.MimeTypeMap
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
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
import java.io.FileOutputStream
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    internal companion object {
        const val ACTION_CLEAR_SESSION = "com.aistudiomobile.app.CLEAR_SESSION"
        const val EXTRA_CLEAR_SESSION_TOKEN = "clear_session_token"
        const val SESSION_PREFS = "session"
        const val KEY_CLEAR_SESSION_TOKEN = "clear_session_token"
        private const val TAG = "AIStudioMobile"
        private const val HOME_URL = "https://aistudio.google.com/"
        private const val AI_STUDIO_ORIGIN = "https://aistudio.google.com"
        private const val SPLASH_TIMEOUT_MS = 1_100L
        private const val WEB_STATE = "ai_studio_web_state"
        private const val KEY_APP_LINK_PROMPT_SHOWN = "app_link_prompt_shown"
        private const val SESSION_RECOVERY_MIN_INTERVAL_MS = 180_000L
        private const val MAX_BLOB_BYTES = 256L * 1024 * 1024
        private const val MAX_BLOB_CHUNK_BASE64_CHARS = 64 * 1024
        private const val MAX_DATA_URL_CHARS = 96 * 1024 * 1024
        private const val CAPTURE_MAX_AGE_MS = 24L * 60 * 60 * 1000

        // WebView startup and cookie persistence outlive any one Activity.
        // Keep them off the download queue.
        val webWorker = Executors.newSingleThreadExecutor()

    }

    private lateinit var root: View
    private lateinit var webContainer: FrameLayout
    private lateinit var progress: LinearProgressIndicator
    private var offlineView: View? = null
    private lateinit var webView: WebView
    private var pendingWebState: Bundle? = null
    private var pendingIntentUrl: String? = null
    private var pendingClearSession = false

    private var popupDialog: Dialog? = null
    private var popupWebView: WebView? = null
    private var popupProgress: LinearProgressIndicator? = null
    private var isDismissingPopup = false

    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var fileChooserOwner: WebView? = null
    private val pendingCaptures = mutableListOf<Pair<Uri, File>>()
    private var pendingPermissionRequest: PermissionRequest? = null
    private var pendingPermissionOwner: WebView? = null
    private var pendingLegacyDownload: PendingDownload? = null

    private var sessionKeepAwake = false
    private var currentUrl = HOME_URL
    private var crashedUrl: String? = null
    private var lastCrashAt = 0L
    private var lastBackPress = 0L
    private var launchContentReady = false
    private var regionBlocked = false
    private var lastSessionRecoveryAt = 0L

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val blobExports = mutableMapOf<String, BlobExport>()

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

    /** A finished download waiting to be written to Downloads/AI Studio. */
    private data class PendingDownload(val name: String, val mime: String, val file: File)

    /** An in-flight chunked blob export streaming into a cache file. */
    private class BlobExport(
        val name: String,
        val mime: String,
        val file: File,
        val stream: FileOutputStream,
        var bytes: Long = 0
    )

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val request = pendingPermissionRequest
            pendingPermissionRequest = null
            pendingPermissionOwner = null
            if (request == null) return@registerForActivityResult
            val grantedResources = request.resources.filter { resource ->
                when (resource) {
                    PermissionRequest.RESOURCE_AUDIO_CAPTURE ->
                        result[Manifest.permission.RECORD_AUDIO] == true ||
                            hasPermission(Manifest.permission.RECORD_AUDIO)
                    PermissionRequest.RESOURCE_VIDEO_CAPTURE ->
                        result[Manifest.permission.CAMERA] == true ||
                            hasPermission(Manifest.permission.CAMERA)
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
            fileChooserOwner = null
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
                    pendingCaptures.firstOrNull { it.second.length() > 0L }
                        ?.let { uris.add(it.first) }
                }
            }
            callback?.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
            // Delete capture targets the user did not pick; the picked file
            // must stay until the page has read it (aged out by cleanup).
            val chosen = uris.toSet()
            pendingCaptures.forEach { (uri, file) ->
                if (uri !in chosen) file.delete()
            }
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
                    pending.file.delete()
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
        handleLaunchIntent(intent, coldStart = true)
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
        cleanupOldCaptures()
        startWebEngine()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent, coldStart = false)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val textZoom = (newConfig.fontScale * 100).toInt().coerceIn(85, 130)
        if (::webView.isInitialized) webView.settings.textZoom = textZoom
        popupWebView?.settings?.textZoom = textZoom
    }

    private fun handleLaunchIntent(intent: Intent?, coldStart: Boolean) {
        if (intent == null) return
        when {
            intent.action == ACTION_CLEAR_SESSION -> {
                if (!isAuthorizedClearSession(intent)) return
                if (coldStart || !::webView.isInitialized) {
                    pendingClearSession = true
                    pendingWebState = null
                } else {
                    clearSession()
                }
            }
            intent.action == Intent.ACTION_VIEW -> {
                val url = intent.data?.toString() ?: return
                val uri = Uri.parse(url)
                if (AppLogic.isSecureInternalUrl(uri.scheme, uri.host, uri.port)) {
                    if (coldStart || !::webView.isInitialized) {
                        pendingIntentUrl = url
                        pendingWebState = null
                    } else {
                        hideOffline()
                        webView.loadUrl(url)
                    }
                }
            }
        }
    }

    private fun startWebEngine() {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.START_SAFE_BROWSING)) {
            WebViewCompat.startSafeBrowsing(applicationContext) { }
        }
        WebViewCompat.startUpWebView(
            applicationContext,
            WebViewStartUpConfig.Builder(webWorker).build(),
            object : WebViewOutcomeReceiver<WebViewStartUpResult, WebViewStartupException> {
                override fun onResult(result: WebViewStartUpResult) {
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        if (::webView.isInitialized) return@runOnUiThread
                        if (pendingWebState == null && pendingIntentUrl == null) preconnectHome()
                        setupWebView()
                        when {
                            pendingClearSession -> {
                                pendingClearSession = false
                                clearSession()
                            }
                            pendingIntentUrl != null -> {
                                webView.loadUrl(pendingIntentUrl!!)
                                pendingIntentUrl = null
                            }
                            else -> {
                                val restored = pendingWebState?.let(webView::restoreState)
                                val hasHistory = restored != null &&
                                    webView.copyBackForwardList().size > 0 &&
                                    !webView.url.isNullOrBlank()
                                if (hasHistory) {
                                    progress.isVisible = false
                                    launchContentReady = true
                                } else {
                                    webView.loadUrl(HOME_URL)
                                }
                            }
                        }
                        pendingWebState = null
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

    @OptIn(Profile.ExperimentalPreconnect::class)
    @SuppressLint("UnsafeOptInUsageError")
    private fun preconnectHome() {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.PRECONNECT) &&
            WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        ) {
            // Use Chromium's own connection pool and the existing signed-in profile.
            try {
                ProfileStore.getInstance().getOrCreateProfile(Profile.DEFAULT_PROFILE_NAME)
                    .preconnect(HOME_URL)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Preconnect unavailable; continuing with normal navigation", e)
            }
        }
    }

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
        installDocumentScripts(view)
        installBridge(view)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.BACK_FORWARD_CACHE)) {
            WebSettingsCompat.setBackForwardCacheEnabled(view.settings, true)
        }

        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                webView: WebView,
                request: WebResourceRequest
            ): Boolean = handleUrl(webView, request.url)

            override fun onReceivedHttpError(
                webView: WebView,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse
            ) {
                // Region blocks are reported by the page script, which can
                // read the response body; here we only log status and host
                // (never the full URL, which can carry tokens).
                if (errorResponse.statusCode == 403) {
                    Log.w(TAG, "HTTP 403 from ${request.url?.host}")
                }
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                progress.isIndeterminate = false
                progress.progress = 0
                progress.isVisible = true
                val pageUri = url?.let { Uri.parse(it) }
                if (!AppLogic.isMediaPermissionOrigin(
                        pageUri?.scheme,
                        pageUri?.host,
                        pageUri?.port ?: -1
                    )
                ) {
                    sessionKeepAwake = false
                    applyKeepAwake()
                }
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
                    maybePromptForAppLinks()
                }
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (!request.isForMainFrame) return
                // ERR_ABORTED (-3) fires on interrupted/redirected
                // navigations and stopLoading(); it is not a page failure.
                if (error.errorCode == -3) return
                progress.isVisible = false
                if (!isOnline()) {
                    showOffline(R.string.offline_title, R.string.offline_message)
                } else {
                    showOffline(R.string.error_title, R.string.error_message)
                }
                Log.w(TAG, "Main frame error: ${error.errorCode} ${error.description}")
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?
            ) {
                // Never proceed past a certificate error in a signed-in shell.
                handler?.cancel()
                progress.isVisible = false
                showOffline(R.string.error_title, R.string.error_message)
                Log.w(TAG, "SSL error: ${error?.primaryError}")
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

        view.webChromeClient = buildChromeClient(owner = view, popup = false)
        view.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            handleDownload(view, url, userAgent, contentDisposition, mimeType)
        }
        return view
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun applyCommonSettings(view: WebView) {
        view.setBackgroundColor(ContextCompat.getColor(this, R.color.bg))
        val settings = view.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.setSupportMultipleWindows(true)
        // window.open only from a user gesture (OAuth clicks still work);
        // pages cannot spawn popups on their own.
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.mediaPlaybackRequiresUserGesture = false
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.loadsImagesAutomatically = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        // AI Studio does not need location; deny it outright.
        settings.setGeolocationEnabled(false)
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.defaultTextEncodingName = "UTF-8"
        // Respect the system font-size setting instead of pinning 100%.
        settings.textZoom = (resources.configuration.fontScale * 100).toInt().coerceIn(85, 130)
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = false
        settings.userAgentString = mobileUserAgent
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, true)
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            // Google sign-in flows need third-party cookies inside the shell.
            setAcceptThirdPartyCookies(view, true)
        }
    }

    /** AI Studio redirects blocked regions here instead of showing the playground. */
    private fun isRegionPage(url: String?): Boolean =
        url != null && url.startsWith("https://aistudio.google.com/docs/available-regions")

    private fun installDocumentScripts(view: WebView) {
        installDocumentScript(view, PageScripts.SESSION_RECOVERY, "Session recovery")
        installDocumentScript(view, PageScripts.SCROLL_ANCHOR, "Reply scroll anchor")
    }

    private fun installDocumentScript(view: WebView, script: String, label: String) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        try {
            WebViewCompat.addDocumentStartJavaScript(view, script, setOf(AI_STUDIO_ORIGIN))
        } catch (t: Throwable) {
            Log.w(TAG, "$label script unavailable", t)
        }
    }

    /**
     * Origin-locked native bridge. Unlike addJavascriptInterface, which is
     * exposed to every frame of every origin with no way to verify the
     * caller, addWebMessageListener only exposes AndroidBridge to pages on
     * https://aistudio.google.com and reports the verified source origin.
     */
    private fun installBridge(view: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            Log.w(TAG, "Web message listener unsupported; blob downloads unavailable")
            return
        }
        try {
            WebViewCompat.addWebMessageListener(
                view,
                "AndroidBridge",
                setOf(AI_STUDIO_ORIGIN)
            ) { _, message, sourceOrigin, isMainFrame, _ ->
                if (!isMainFrame) return@addWebMessageListener
                if (!AppLogic.isSecureInternalUrl(
                        sourceOrigin.scheme,
                        sourceOrigin.host,
                        sourceOrigin.port
                    ) ||
                    sourceOrigin.host != "aistudio.google.com"
                ) return@addWebMessageListener
                val data = message.data ?: return@addWebMessageListener
                handleBridgeMessage(data)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Bridge unavailable", t)
        }
    }

    private fun handleBridgeMessage(data: String) {
        val json = try {
            JSONObject(data)
        } catch (t: Throwable) {
            return
        }
        when (json.optString("type")) {
            "regionBlocked" -> runOnUiThread { onRegionBlocked() }
            "sessionRecover" -> runOnUiThread { recoverSession() }
            "blobStart" -> startBlobExport(json)
            "blobChunk" -> appendBlobChunk(json)
            "blobEnd" -> finishBlobExport(json.optString("id"))
            "blobError" -> {
                cancelBlobExport(json.optString("id"))
                Log.w(TAG, "Blob export error: ${json.optString("message").take(200)}")
                toastOnUi(R.string.download_failed)
            }
        }
    }

    /**
     * Reload once to mint a fresh AI Studio session token. The rate limit
     * lives here, not in page storage, so it cannot be bypassed or lost.
     */
    private fun recoverSession() {
        if (!::webView.isInitialized || regionBlocked) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastSessionRecoveryAt < SESSION_RECOVERY_MIN_INTERVAL_MS) return
        lastSessionRecoveryAt = now
        Log.w(TAG, "Recovering stale AI Studio session; reloading")
        webView.reload()
    }

    private fun onRegionBlocked() {
        if (!::webView.isInitialized) return
        if (!regionBlocked) {
            regionBlocked = true
            currentUrl = HOME_URL
            try {
                webView.stopLoading()
            } catch (t: Throwable) {
                Log.w(TAG, "Unable to stop blocked navigation", t)
            }
        }
        showOffline(R.string.region_title, R.string.region_message)
    }

    private fun buildChromeClient(
        owner: WebView,
        popup: Boolean,
        popupBar: LinearProgressIndicator? = null,
        popupTitle: TextView? = null
    ): WebChromeClient = object : WebChromeClient() {

        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            val bar = if (popup) popupBar ?: return else progress
            if (!popup) bar.isIndeterminate = false
            bar.isVisible = newProgress < 100 && (popup || offlineView?.isVisible != true)
            if (bar.isVisible) bar.setProgressCompat(newProgress, false)
        }

        override fun onReceivedTitle(view: WebView?, title: String?) {
            if (popup && popupTitle != null) {
                popupTitle.text = title?.takeIf { it.isNotBlank() }
                    ?: getString(R.string.popup_title)
            }
        }

        override fun onCreateWindow(
            view: WebView?,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message
        ): Boolean = openPopup(resultMsg)

        override fun onCloseWindow(window: WebView) {
            if (window === popupWebView) dismissPopup()
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            handleWebPermissionRequest(owner, request)
        }

        override fun onShowFileChooser(
            webView: WebView?,
            filePathCallback: ValueCallback<Array<Uri>>?,
            fileChooserParams: FileChooserParams?
        ): Boolean = launchFileChooser(owner, filePathCallback, fileChooserParams)

        override fun onGeolocationPermissionsShowPrompt(
            origin: String?,
            callback: GeolocationPermissions.Callback?
        ) {
            callback?.invoke(origin, false, false)
        }

        override fun onJsAlert(
            view: WebView?,
            url: String?,
            message: String?,
            result: JsResult?
        ): Boolean {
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
                Log.d(
                    TAG,
                    "[web] ${consoleMessage.message()} " +
                        "(${consoleMessage.sourceId()}:${consoleMessage.lineNumber()})"
                )
            }
            return true
        }
    }

    private fun handleUrl(owner: WebView, uri: Uri): Boolean {
        return when (uri.scheme?.lowercase()) {
            "https" -> {
                if (AppLogic.isSecureInternalUrl(uri.scheme, uri.host, uri.port)) {
                    false
                } else {
                    openExternal(uri)
                    true
                }
            }
            "http" -> {
                if (AppLogic.isInternalHost(uri.host) && (uri.port == -1 || uri.port == 80)) {
                    // Never load a signed-in host over cleartext; upgrade it.
                    owner.loadUrl(
                        uri.buildUpon()
                            .scheme("https")
                            .apply { if (uri.port == 80) authority(uri.host) }
                            .build()
                            .toString()
                    )
                } else {
                    openExternal(uri)
                }
                true
            }
            "intent" -> {
                try {
                    val intent = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME)
                    intent.component = null
                    intent.selector = null
                    intent.addCategory(Intent.CATEGORY_BROWSABLE)
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    val resolved = packageManager.resolveActivity(
                        intent,
                        PackageManager.MATCH_DEFAULT_ONLY
                    )
                    if (resolved != null) {
                        startActivity(intent)
                    } else {
                        val fallback = intent.getStringExtra("browser_fallback_url")
                            ?.let { Uri.parse(it) }
                        if (fallback != null &&
                            (fallback.scheme == "https" || fallback.scheme == "http")
                        ) {
                            openExternal(fallback)
                        }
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
            // Generated previews and in-page anchors stay in the WebView.
            "about", "blob" -> false
            // file:, content:, data:, javascript: and every unknown scheme
            // are blocked rather than handed to another app.
            else -> true
        }
    }

    private fun openExternal(uri: Uri) {
        val scheme = uri.scheme?.lowercase()
        if (scheme == "http" || scheme == "https") {
            try {
                CustomTabsIntent.Builder()
                    .setShowTitle(true)
                    .build()
                    .launchUrl(this, uri)
                return
            } catch (t: Throwable) {
                Log.w(TAG, "Custom Tab failed; falling back to browser", t)
            }
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (t: ActivityNotFoundException) {
            toast(R.string.no_browser)
        } catch (t: Throwable) {
            toast(R.string.no_browser)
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
        installDocumentScripts(popup)
        installBridge(popup)
        popup.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                webView: WebView,
                request: WebResourceRequest
            ): Boolean = handleUrl(webView, request.url)

            override fun onPageFinished(view: WebView?, url: String?) {
                bar.isVisible = false
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (request.isForMainFrame) bar.isVisible = false
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?
            ) {
                handler?.cancel()
                bar.isVisible = false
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
            owner = popup,
            popup = true,
            popupBar = bar,
            popupTitle = titleView
        )
        popup.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            handleDownload(popup, url, userAgent, contentDisposition, mimeType)
        }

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

        transport.webView = popup
        resultMsg.sendToTarget()
        return true
    }

    private fun dismissPopup() {
        if (isDismissingPopup) return
        val dialog = popupDialog ?: return
        isDismissingPopup = true
        val popup = popupWebView
        popupDialog = null
        popupWebView = null
        popupProgress = null
        dialog.setOnDismissListener(null)
        popup?.let(::cancelPendingWebViewRequests)
        try {
            dialog.dismiss()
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

    private fun cancelPendingWebViewRequests(owner: WebView) {
        if (fileChooserOwner === owner) {
            fileChooserCallback?.onReceiveValue(null)
            fileChooserCallback = null
            fileChooserOwner = null
            pendingCaptures.forEach { it.second.delete() }
            pendingCaptures.clear()
        }
        if (pendingPermissionOwner === owner) {
            pendingPermissionRequest?.deny()
            pendingPermissionRequest = null
            pendingPermissionOwner = null
        }
    }

    private fun handleWebPermissionRequest(owner: WebView, request: PermissionRequest) {
        // Mic/camera are only ever granted to AI Studio itself, never to
        // whatever origin happens to ask inside the shell.
        val origin = request.origin
        if (!AppLogic.isMediaPermissionOrigin(origin?.scheme, origin?.host, origin?.port ?: -1)) {
            Log.w(TAG, "Denied media permission for origin ${origin?.host}")
            request.deny()
            return
        }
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
            pendingPermissionOwner = owner
            permissionLauncher.launch(wanted.toTypedArray())
        }
    }

    private fun launchFileChooser(
        owner: WebView,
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
        fileChooserOwner = owner
        pendingCaptures.clear()
        cleanupOldCaptures()

        val rawAccepts = params?.acceptTypes
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()
        val mimeMap = MimeTypeMap.getSingleton()
        val accepts = AppLogic.mimeTypesForAccept(rawAccepts) { extension ->
            mimeMap.getMimeTypeFromExtension(extension)
        }
        val multiple = params?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE

        val content = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (accepts.size == 1) accepts[0] else "*/*"
            if (accepts.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, accepts.toTypedArray())
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
        }
        val chooser = Intent.createChooser(content, getString(R.string.choose_file))

        val cameraIntents = mutableListOf<Intent>()
        if (AppLogic.acceptWants(accepts, "image")) {
            newCaptureTarget("jpg")?.let { (uri, _) ->
                cameraIntents.add(captureIntent(MediaStore.ACTION_IMAGE_CAPTURE, uri))
            }
        }
        if (AppLogic.acceptWants(accepts, "video")) {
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
            fileChooserOwner = null
            pendingCaptures.forEach { it.second.delete() }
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
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            clipData = ClipData.newRawUri("output", output)
        }
    }

    private fun cleanupOldCaptures() {
        ioExecutor.execute {
            try {
                val directory = File(cacheDir, "uploads")
                val cutoff = System.currentTimeMillis() - CAPTURE_MAX_AGE_MS
                directory.listFiles()?.forEach { file ->
                    if (file.lastModified() < cutoff) file.delete()
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Capture cleanup failed", t)
            }
        }
    }

    private fun handleDownload(
        owner: WebView,
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?
    ) {
        when {
            url.startsWith("blob:", ignoreCase = true) -> requestBlobExport(owner, url)
            url.startsWith("data:", ignoreCase = true) ->
                saveDataUrl(url, mimeType, contentDisposition)
            url.startsWith("https://", ignoreCase = true) ||
                url.startsWith("http://", ignoreCase = true) ->
                enqueueDownloadManager(url, userAgent, contentDisposition, mimeType)
            else -> toast(R.string.download_failed)
        }
    }

    /**
     * Streams a blob: download to native code in chunks. The old approach
     * read the whole file as one base64 string, which OOMs on large audio /
     * video exports; this keeps only one chunk in memory at a time and
     * enforces a hard size cap on the native side.
     */
    private fun requestBlobExport(owner: WebView, blobUrl: String) {
        val script = """
            (function () {
              var url = ${JSONObject.quote(blobUrl)};
              var id = 'blob-' + Date.now() + '-' + Math.random().toString(36).slice(2);
              function post(message) {
                window.AndroidBridge.postMessage(JSON.stringify(message));
              }
              function fail(error) {
                try { post({ type: 'blobError', id: id, message: String(error) }); } catch (e) {}
              }
              if (!window.AndroidBridge || typeof window.AndroidBridge.postMessage !== 'function') {
                return;
              }
              fetch(url).then(function (response) {
                var mime = (response.headers && response.headers.get('content-type')) ||
                  'application/octet-stream';
                post({
                  type: 'blobStart', id: id,
                  title: document.title || 'download', mime: mime
                });
                if (!response.body || !response.body.getReader) {
                  return response.arrayBuffer().then(function (buffer) {
                    sendBytes(new Uint8Array(buffer));
                    post({ type: 'blobEnd', id: id });
                  });
                }
                var reader = response.body.getReader();
                var pending = new Uint8Array(0);
                function pump() {
                  return reader.read().then(function (result) {
                    if (result.done) {
                      if (pending.length) sendBytes(pending);
                      post({ type: 'blobEnd', id: id });
                      return;
                    }
                    var merged = new Uint8Array(pending.length + result.value.length);
                    merged.set(pending, 0);
                    merged.set(result.value, pending.length);
                    // Base64-encode only whole 3-byte groups; keep the rest.
                    var whole = merged.length - (merged.length % 3);
                    if (whole > 0) sendBytes(merged.subarray(0, whole));
                    pending = merged.slice(whole);
                    return pump();
                  });
                }
                return pump();
              }).catch(fail);

              function sendBytes(bytes) {
                var CHUNK = 3 * 16384;
                for (var offset = 0; offset < bytes.length; offset += CHUNK) {
                  var slice = bytes.subarray(offset, Math.min(offset + CHUNK, bytes.length));
                  var binary = '';
                  for (var i = 0; i < slice.length; i += 8192) {
                    binary += String.fromCharCode.apply(
                      null, slice.subarray(i, Math.min(i + 8192, slice.length)));
                  }
                  post({ type: 'blobChunk', id: id, data: btoa(binary) });
                }
              }
            })();
        """.trimIndent()
        owner.evaluateJavascript(script, null)
    }

    private fun startBlobExport(json: JSONObject) {
        val id = json.optString("id")
        if (id.isBlank()) return
        val mime = json.optString("mime").substringBefore(';').trim()
            .ifBlank { "application/octet-stream" }
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
        val name = AppLogic.fileNameFromTitle(json.optString("title"), extension)
        ioExecutor.execute {
            try {
                val directory = File(cacheDir, "downloads")
                if (!directory.exists()) directory.mkdirs()
                val file = File.createTempFile("blob_", ".part", directory)
                synchronized(blobExports) {
                    blobExports.remove(id)?.let { stale ->
                        stale.stream.close()
                        stale.file.delete()
                    }
                    blobExports[id] = BlobExport(name, mime, file, FileOutputStream(file))
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Blob export start failed", t)
                toastOnUi(R.string.download_failed)
            }
        }
    }

    private fun appendBlobChunk(json: JSONObject) {
        val id = json.optString("id")
        val data = json.optString("data")
        if (id.isBlank() || data.isEmpty()) return
        if (data.length > MAX_BLOB_CHUNK_BASE64_CHARS) {
            cancelBlobExport(id)
            toastOnUi(R.string.download_too_large)
            return
        }
        ioExecutor.execute {
            val export = synchronized(blobExports) { blobExports[id] } ?: return@execute
            try {
                val bytes = Base64.decode(data, Base64.DEFAULT)
                export.bytes += bytes.size
                if (export.bytes > MAX_BLOB_BYTES) {
                    cancelBlobExport(id)
                    toastOnUi(R.string.download_too_large)
                    return@execute
                }
                export.stream.write(bytes)
            } catch (t: Throwable) {
                Log.e(TAG, "Blob chunk failed", t)
                cancelBlobExport(id)
                toastOnUi(R.string.download_failed)
            }
        }
    }

    private fun finishBlobExport(id: String) {
        if (id.isBlank()) return
        ioExecutor.execute {
            val export = synchronized(blobExports) { blobExports.remove(id) } ?: return@execute
            try {
                export.stream.flush()
                export.stream.close()
                if (export.bytes == 0L) {
                    export.file.delete()
                    toastOnUi(R.string.download_failed)
                } else {
                    queueDownload(PendingDownload(export.name, export.mime, export.file))
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Blob export finish failed", t)
                export.file.delete()
                toastOnUi(R.string.download_failed)
            }
        }
    }

    private fun cancelBlobExport(id: String) {
        if (id.isBlank()) return
        ioExecutor.execute {
            val export = synchronized(blobExports) { blobExports.remove(id) } ?: return@execute
            try {
                export.stream.close()
            } catch (t: Throwable) {
                // Already closed.
            }
            export.file.delete()
        }
    }

    private fun saveDataUrl(url: String, mimeHint: String?, contentDisposition: String?) {
        if (url.length > MAX_DATA_URL_CHARS) {
            toast(R.string.download_too_large)
            return
        }
        ioExecutor.execute {
            var temp: File? = null
            try {
                val commaIndex = url.indexOf(',')
                if (commaIndex < 0) throw IllegalArgumentException("Malformed data URL")
                val meta = url.substring(5, commaIndex)
                val isBase64 = meta.split(';').any { it.equals("base64", ignoreCase = true) }
                val mime = meta.substringBefore(';').ifBlank {
                    mimeHint?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
                }
                val directory = File(cacheDir, "downloads")
                if (!directory.exists()) directory.mkdirs()
                temp = File.createTempFile("data_", ".part", directory)
                FileOutputStream(temp).use { stream ->
                    DataUrlDecoder.copyPayload(url, commaIndex + 1, isBase64, stream)
                }
                val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
                val name = if (contentDisposition != null) {
                    AppLogic.sanitizeDownloadName(
                        URLUtil.guessFileName(url, contentDisposition, mime)
                    )
                } else {
                    AppLogic.fileNameFromTitle(null, extension)
                }
                queueDownload(PendingDownload(name, mime, temp))
                temp = null
            } catch (t: Throwable) {
                Log.e(TAG, "Data URL save failed", t)
                temp?.delete()
                toastOnUi(R.string.download_failed)
            }
        }
    }

    private fun enqueueDownloadManager(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?
    ) {
        try {
            val name = AppLogic.sanitizeDownloadName(
                URLUtil.guessFileName(url, contentDisposition, mimeType)
            )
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
                // Session cookies only ever go to an internal host.
                val downloadUri = Uri.parse(url)
                val cookie = CookieManager.getInstance().getCookie(url)
                if (!cookie.isNullOrBlank() &&
                    AppLogic.isSecureInternalUrl(
                        downloadUri.scheme,
                        downloadUri.host,
                        downloadUri.port
                    )
                ) {
                    addRequestHeader("Cookie", cookie)
                }
                addRequestHeader("User-Agent", userAgent ?: mobileUserAgent)
            }
            getSystemService(DownloadManager::class.java).enqueue(request)
            toast(R.string.download_started)
        } catch (t: Throwable) {
            Log.e(TAG, "DownloadManager enqueue failed", t)
            toast(R.string.download_failed)
        }
    }

    private fun queueDownload(download: PendingDownload) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            !hasPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        ) {
            pendingLegacyDownload?.file?.delete()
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
        } finally {
            download.file.delete()
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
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
            download.file.inputStream().use { input ->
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

    @Suppress("DEPRECATION")
    private fun saveWithLegacyStorage(download: PendingDownload) {
        val directory = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "AI Studio"
        )
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("Unable to create downloads directory")
        }
        // Name is already sanitized to a single path segment; never
        // overwrite an existing file silently.
        var file = File(directory, download.name)
        if (file.exists()) {
            val dot = download.name.lastIndexOf('.')
            val base = if (dot > 0) download.name.substring(0, dot) else download.name
            val extension = if (dot > 0) download.name.substring(dot) else ""
            var counter = 1
            while (file.exists()) {
                file = File(directory, "$base ($counter)$extension")
                counter++
            }
        }
        download.file.inputStream().use { input ->
            FileOutputStream(file).use { output -> input.copyTo(output) }
        }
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
                val popup = popupWebView
                if (popupDialog?.isShowing == true && popup != null) {
                    if (popup.canGoBack()) {
                        popup.goBack()
                    } else {
                        dismissPopup()
                    }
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
            progress.isIndeterminate = true
            progress.isVisible = true
            startWebEngine()
            return
        }
        val blocked = regionBlocked
        regionBlocked = false
        val crashed = crashedUrl
        crashedUrl = null
        when {
            blocked -> webView.loadUrl(HOME_URL)
            crashed != null -> webView.loadUrl(crashed)
            webView.url.isNullOrBlank() -> webView.loadUrl(HOME_URL)
            else -> webView.reload()
        }
    }

    private fun recoverFromRendererCrash() {
        val urlToRestore = webView.url?.takeIf { it.isNotBlank() } ?: currentUrl
        cancelPendingWebViewRequests(webView)
        sessionKeepAwake = false
        applyKeepAwake()
        try {
            webContainer.removeView(webView)
            webView.destroy()
        } catch (t: Throwable) {
            Log.w(TAG, "WebView cleanup after crash failed", t)
        }
        setupWebView()
        val now = SystemClock.elapsedRealtime()
        val crashLoop = now - lastCrashAt < 30_000L
        lastCrashAt = now
        if (crashLoop) {
            // Second crash in quick succession: stop auto-reloading the
            // page that keeps killing the renderer and let the user retry.
            crashedUrl = urlToRestore
            showOffline(R.string.crash_title, R.string.crash_message)
        } else {
            hideOffline()
            progress.isVisible = true
            webView.loadUrl(urlToRestore)
        }
    }

    private fun isAuthorizedClearSession(intent: Intent): Boolean {
        val token = intent.getStringExtra(EXTRA_CLEAR_SESSION_TOKEN)
        val expected = getSharedPreferences(SESSION_PREFS, MODE_PRIVATE)
            .getString(KEY_CLEAR_SESSION_TOKEN, null)
        return AppLogic.tokensMatch(expected, token)
    }

    private fun consumeClearSessionToken() {
        getSharedPreferences(SESSION_PREFS, MODE_PRIVATE)
            .edit()
            .remove(KEY_CLEAR_SESSION_TOKEN)
            .apply()
        intent?.removeExtra(EXTRA_CLEAR_SESSION_TOKEN)
    }

    private fun maybePromptForAppLinks() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (isFinishing || isDestroyed || regionBlocked) return
        val prefs = getSharedPreferences(SESSION_PREFS, MODE_PRIVATE)
        if (prefs.getBoolean(KEY_APP_LINK_PROMPT_SHOWN, false)) return
        prefs.edit().putBoolean(KEY_APP_LINK_PROMPT_SHOWN, true).apply()
        AlertDialog.Builder(this)
            .setTitle(R.string.app_links_title)
            .setMessage(R.string.app_links_message)
            .setPositiveButton(R.string.app_links_settings) { _, _ -> openAppLinkSettings() }
            .setNegativeButton(R.string.app_links_later, null)
            .show()
    }

    private fun openAppLinkSettings() {
        try {
            startActivity(
                Intent(
                    android.provider.Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS,
                    Uri.fromParts("package", packageName, null)
                )
            )
        } catch (t: Throwable) {
            openAppSettings()
        }
    }

    private fun clearSession() {
        if (!::webView.isInitialized) return
        consumeClearSessionToken()
        pendingClearSession = false
        dismissPopup()
        cancelPendingWebViewRequests(webView)
        sessionKeepAwake = false
        applyKeepAwake()
        webView.stopLoading()
        CookieManager.getInstance().removeAllCookies {
            webWorker.execute {
                flushCookies()
                runOnUiThread {
                    if (isFinishing || isDestroyed || !::webView.isInitialized) {
                        return@runOnUiThread
                    }
                    webView.loadUrl(HOME_URL)
                    toast(R.string.session_cleared)
                }
            }
        }
        WebStorage.getInstance().deleteAllData()
        webView.clearCache(true)
        webView.clearHistory()
        webView.clearFormData()
        regionBlocked = false
        currentUrl = HOME_URL
        hideOffline()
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
        if (::webView.isInitialized) webView.onResume()
        popupWebView?.onResume()
        // A region block is decided by the network exit. The user usually
        // leaves the app to switch the VPN region, so reload once they
        // come back.
        if (regionBlocked && ::webView.isInitialized) {
            regionBlocked = false
            currentUrl = HOME_URL
            webView.loadUrl(HOME_URL)
        }
    }

    override fun onPause() {
        if (::webView.isInitialized) {
            webWorker.execute { flushCookies() }
            webView.onPause()
        }
        popupWebView?.onPause()
        sessionKeepAwake = false
        applyKeepAwake()
        super.onPause()
    }

    override fun onDestroy() {
        dismissPopup()
        fileChooserCallback?.onReceiveValue(null)
        fileChooserCallback = null
        fileChooserOwner = null
        pendingCaptures.forEach { it.second.delete() }
        pendingCaptures.clear()
        pendingPermissionRequest?.deny()
        pendingPermissionRequest = null
        pendingPermissionOwner = null
        pendingLegacyDownload?.file?.delete()
        pendingLegacyDownload = null
        synchronized(blobExports) {
            blobExports.values.forEach { export ->
                try {
                    export.stream.close()
                } catch (t: Throwable) {
                    // Already closed.
                }
                export.file.delete()
            }
            blobExports.clear()
        }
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
}
