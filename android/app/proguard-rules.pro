# Keep Trigono JS bridge methods exposed to WebView
-keepclassmembers class com.trigono.app.bridge.TrigonoApiBridge$NativeJsInterface {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep Firebase Realtime Database model classes
-keepclassmembers class com.trigono.app.model.** {
    *;
}
-keepattributes Signature
-keepattributes *Annotation*
