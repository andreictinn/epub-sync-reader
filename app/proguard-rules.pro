# Preserve stack trace readability in Diagnostics and crash logs
-keepattributes SourceFile,LineNumberTable,*Annotation*,InnerClasses,Signature,EnclosingMethod

# kotlinx.serialization (SyncModels & JSON payloads)
-keep,includedescriptorclasses class com.andrei.epubsync.data.model.**$$serializer { *; }
-keepclassmembers class com.andrei.epubsync.data.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.andrei.epubsync.data.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}

# Room Database & Entities
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep class com.andrei.epubsync.data.db.**_Impl { *; }

# Readium 3.x Navigator WebView JS bridges & Fragments
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class org.readium.r2.navigator.epub.EpubNavigatorFragment { *; }
-keep class org.readium.r2.shared.publication.** { *; }
-dontwarn org.readium.**
