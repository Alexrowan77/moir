-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**

-keepclassmembers class com.example.fastfloatingmacro.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.fastfloatingmacro.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.fastfloatingmacro.**$$serializer { *; }
