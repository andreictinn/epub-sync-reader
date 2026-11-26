-keepattributes *Annotation*,InnerClasses,Signature,EnclosingMethod
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}

-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
