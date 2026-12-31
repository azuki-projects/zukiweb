# Zuki Browser ProGuard / R8 Rules
# Protects release builds compiled with R8/ProGuard shrinking enabled (e.g. in CodeAssist IDE).

# Keep readable line numbers and source file names in stack traces
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

# Keep all WebView @JavascriptInterface methods (used by sandboxed Zuki Plugins)
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.zuki.browser.PluginAPI {
    public *;
}

# Keep main entry points and app classes instantiated by Android framework / reflection
-keep public class com.zuki.browser.MainActivity { *; }
-keep class com.zuki.browser.** { *; }

# Keep AndroidX AppCompat, RecyclerView, and FileProvider components
-keep class androidx.appcompat.** { *; }
-keep class androidx.recyclerview.** { *; }
-keep class androidx.core.content.FileProvider { *; }

# Suppress harmless warnings from optional WebView/JDK/AndroidX stubs
-dontwarn android.webkit.**
-dontwarn java.nio.file.**
-dontwarn androidx.profileinstaller.**
-dontwarn androidx.concurrent.futures.**
