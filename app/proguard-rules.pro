# GETMODDEVICE WebView wrapper — keep WebView exposed JavaScript interfaces intact.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
