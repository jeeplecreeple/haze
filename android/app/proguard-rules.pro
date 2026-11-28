# The playback engine calls nothing back, but the JNI functions are looked up by these names.
-keep class haze.core.Native { *; }

# kotlinx.serialization: keep the generated serializers of our models.
-keepattributes *Annotation*, InnerClasses, Signature
-keepclassmembers @kotlinx.serialization.Serializable class haze.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class haze.**$$serializer { *; }

-dontwarn org.slf4j.**
-dontwarn javax.annotation.**
