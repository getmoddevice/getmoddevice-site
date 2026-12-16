# GETMODDEVICE WebView wrapper — keep WebView exposed JavaScript interfaces intact.
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class tech.getmoddevice.app.MainActivity$AndroidBridge {
    *;
}
