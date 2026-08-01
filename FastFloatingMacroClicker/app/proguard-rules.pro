# Fast Floating Macro Clicker - keep serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class com.example.fastfloatingmacro.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
