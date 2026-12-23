# Preserve stack trace readability in Diagnostics and crash logs
-keepattributes SourceFile,LineNumberTable,*Annotation*,InnerClasses,Signature,EnclosingMethod

# kotlinx.serialization (all app @Serializable models & JSON payloads)
-keep,includedescriptorclasses class com.andrei.epubsync.**$$serializer { *; }
-keepclassmembers class com.andrei.epubsync.** {
    *** Companion;
}
-keepclasseswithmembers class com.andrei.epubsync.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}

# Room Database & Entities
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep class com.andrei.epubsync.data.db.**_Impl { *; }

# Readium 3.x Toolkit (Streamer, Shared, Navigator child page fragments, serializers & WebView JS bridges)
# Readium AARs do not ship consumer ProGuard rules; preserve all toolkit classes & WebViewAssetLoader bridges.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class org.readium.** { *; }
-keep class androidx.webkit.** { *; }
-dontwarn org.readium.**
