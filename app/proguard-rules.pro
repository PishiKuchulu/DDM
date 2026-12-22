# Vertex Download Manager — R8/ProGuard rules

# Kotlin coroutines
-keepclassmembers class kotlinx.coroutines.** { volatile <fields>; }

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Room generates code that R8 handles natively via its own rules.

# Hilt / Dagger ship consumer rules; nothing extra needed.

# Keep WebView JS interfaces (none registered, kept for safety)
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
