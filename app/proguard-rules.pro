# Keep kotlinx.serialization models for runtime asset manifests
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.openage.android.engine.assets.**$$serializer { *; }
-keepclassmembers class com.openage.android.engine.assets.** {
    *** Companion;
}
-keepclasseswithmembers class com.openage.android.engine.assets.** {
    kotlinx.serialization.KSerializer serializer(...);
}
