# Keep Room entities and Kotlin Serialization models
-keepattributes *Annotation*
-keepclassmembers class * {
    @androidx.room.Entity *;
    @androidx.room.Dao *;
}

# Keep Vosk JNI bindings
-keep class org.vosk.** { *; }
-keep class com.sun.jna.** { *; }
-dontwarn com.sun.jna.**

# Keep ML Kit Translate
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**

# Keep Rust JNI bridge
-keep class com.echo.assistant.nativecore.EchoRustBridge { *; }

