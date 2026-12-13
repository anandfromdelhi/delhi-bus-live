# Keep kotlinx.serialization runtime & generated serializers intact under R8.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.SerializationKt

-keep,includedescriptorclasses class com.cityzip.live.model.**$$serializer { *; }
-keepclassmembers class com.cityzip.live.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.cityzip.live.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Sherpa-ONNX JNI classes intact under R8.
-keep class com.k2fsa.sherpa.onnx.** { *; }
