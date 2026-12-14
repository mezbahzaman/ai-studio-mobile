# Keep the JavaScript bridge surface reachable via reflection.
-keepclassmembers class com.aistudiomobile.app.MainActivity$WebBridge {
    public *;
}

# WebView client/chrome-client callbacks are invoked reflectively by the framework.
-keep class * extends android.webkit.WebViewClient { *; }
-keep class * extends android.webkit.WebChromeClient { *; }

# Keep annotations holding JavaScript interface metadata.
-keepattributes *Annotation*, JavascriptInterface
