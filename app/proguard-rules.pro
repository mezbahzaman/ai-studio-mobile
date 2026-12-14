# WebView client/chrome-client callbacks are invoked reflectively by the framework.
-keep class * extends android.webkit.WebViewClient { *; }
-keep class * extends android.webkit.WebChromeClient { *; }
