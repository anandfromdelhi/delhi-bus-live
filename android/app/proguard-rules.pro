# Disable aggressive R8 bytecode optimizations while keeping shrinking & obfuscation active.
-dontoptimize

# Keep attributes required for kotlinx.serialization generics, reflection, and stack traces.
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod, SourceFile, LineNumberTable
-dontnote kotlinx.serialization.SerializationKt

# Keep kotlinx.serialization runtime & generated serializers across the entire app package.
-if @kotlinx.serialization.Serializable class com.cityzip.live.**
-keep,includedescriptorclasses class <1>$$serializer { *; }
-keepclassmembers class com.cityzip.live.** {
    *** Companion;
    public static ** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep enum values()/valueOf() for app enums used in preferences & serialization.
-keepclassmembers enum com.cityzip.live.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep AndroidViewModel / ViewModel constructors invoked via reflection.
-keepclassmembers class * extends androidx.lifecycle.AndroidViewModel {
    <init>(android.app.Application);
    <init>(android.app.Application, androidx.lifecycle.SavedStateHandle);
}
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    <init>();
    <init>(androidx.lifecycle.SavedStateHandle);
}

# Keep Sherpa-ONNX JNI classes intact under R8.
-keep class com.k2fsa.sherpa.onnx.** { *; }

# Keep MapLibre JNI / native callbacks and options intact.
-keepclasseswithmembernames class org.maplibre.android.** {
    native <methods>;
}
-keep class org.maplibre.android.maps.MapLibreMapOptions { *; }

# Keep Play Core In-App Update classes.
-keep class com.google.android.play.core.** { *; }
-dontwarn com.google.android.play.core.**

# Keep OkHttp / Okio warnings suppressed.
-dontwarn okhttp3.**
-dontwarn okio.**

# Keep RoomDatabase subclasses and their no-arg constructors (e.g. WorkDatabase_Impl).
-keep class * extends androidx.room.RoomDatabase {
    void <init>();
}

# Keep ML Kit Text Recognition registrars and internal classes intact under R8.
-keep class com.google.mlkit.common.** { *; }
-keep class com.google.mlkit.vision.text.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_text_common.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_text_devanagari.** { *; }
