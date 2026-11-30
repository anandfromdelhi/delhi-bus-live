# Keep kotlinx.serialization runtime & generated serializers intact under R8.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.SerializationKt

-keep,includedescriptorclasses class com.delhibus.live.model.**$$serializer { *; }
-keepclassmembers class com.delhibus.live.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.delhibus.live.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
