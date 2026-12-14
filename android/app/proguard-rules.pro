# Keep kotlinx.serialization runtime & generated serializers intact under R8.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.SerializationKt

-keep,includedescriptorclasses class com.cityzip.live.model.**$$serializer { *; }
-keepclassmembers class com.cityzip.live.model.** { *** Companion; }
-keepclasseswithmembers class com.cityzip.live.model.** { kotlinx.serialization.KSerializer serializer(...); }

-keep,includedescriptorclasses class com.cityzip.live.feed.**$$serializer { *; }
-keepclassmembers class com.cityzip.live.feed.** { *** Companion; }
-keepclasseswithmembers class com.cityzip.live.feed.** { kotlinx.serialization.KSerializer serializer(...); }

-keep,includedescriptorclasses class com.cityzip.live.telemetry.**$$serializer { *; }
-keepclassmembers class com.cityzip.live.telemetry.** { *** Companion; }
-keepclasseswithmembers class com.cityzip.live.telemetry.** { kotlinx.serialization.KSerializer serializer(...); }

-keep,includedescriptorclasses class com.cityzip.live.location.**$$serializer { *; }
-keepclassmembers class com.cityzip.live.location.** { *** Companion; }
-keepclasseswithmembers class com.cityzip.live.location.** { kotlinx.serialization.KSerializer serializer(...); }

-keep,includedescriptorclasses class com.cityzip.live.Main$$serializer { *; }
-keepclassmembers class com.cityzip.live.Main { *** Companion; }
-keepclasseswithmembers class com.cityzip.live.Main { kotlinx.serialization.KSerializer serializer(...); }

# Keep Sherpa-ONNX JNI classes intact under R8.
-keep class com.k2fsa.sherpa.onnx.** { *; }
