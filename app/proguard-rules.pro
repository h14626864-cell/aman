# Aman release rules (R8).
#
# Keep the annotation/generic metadata Room and Moshi read at runtime.
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod, MethodParameters
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ---------------------------------------------------------------- root recorder
# The root path starts this class by name from `app_process` as uid 0. R8 must not
# rename it, and its entry point must survive shrinking, or rooted phones silently
# fall back to the microphone route.
-keep class com.example.capture.RootAudioMain {
    public static void main(java.lang.String[]);
}
# Its constructor is never called from Java/Kotlin (app_process reflects on it).
-keepclassmembers class com.example.capture.RootAudioMain {
    <init>();
}

# ---------------------------------------------------------------- ONNX Runtime
# JNI entry points are looked up by name from the native library.
-keep class ai.onnxruntime.** { *; }
-keepclassmembers class ai.onnxruntime.** {
    native <methods>;
}
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# ---------------------------------------------------------------- Room
# Room generates <Database>_Impl and DAO implementations and reaches them by
# reflection from the RoomDatabase subclass.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keepclassmembers class * {
    @androidx.room.* <methods>;
    @androidx.room.* <fields>;
}
-dontwarn androidx.room.paging.**

# ---------------------------------------------------------------- Moshi
-keep @com.squareup.moshi.JsonClass class * { *; }
-keepclassmembers class * {
    @com.squareup.moshi.Json <fields>;
    @com.squareup.moshi.JsonQualifier <fields>;
}
-keepclasseswithmembers class * {
    @com.squareup.moshi.* <methods>;
}
-dontwarn com.squareup.moshi.**
-keep class kotlin.Metadata { *; }

# ---------------------------------------------------------------- Kotlin / coroutines
# Coroutines load their dispatchers through ServiceLoader and reflect on enums.
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
-dontwarn kotlinx.coroutines.**

# ---------------------------------------------------------------- privileged helper
# The shell/root helper classes are started by name from app_process; keep them whole.
-keep class com.example.capture.** { *; }

# ---------------------------------------------------------------- Compose
# Compose ships its own consumer rules; only silence optional-dependency warnings.
-dontwarn androidx.compose.**
-dontwarn org.jetbrains.annotations.**

# ---------------------------------------------------------------- misc optional deps
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
