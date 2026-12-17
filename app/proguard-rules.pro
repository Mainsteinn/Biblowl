-repackageclasses ''
-allowaccessmodification

# Native DjVu bridge.
-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }

# Readium resolves some services and parsers reflectively; pdfium is called from JNI.
-keep class org.readium.** { *; }
-keep class com.shockwave.** { *; }
-keep class io.legere.pdfiumandroid.** { *; }
-dontwarn org.readium.**

# jsoup and junrar optional integrations.
-dontwarn org.jspecify.annotations.**
-dontwarn com.github.junrar.**
-dontwarn org.slf4j.**
-dontwarn javax.annotation.**
-dontwarn com.google.re2j.**

# Kotlin serialization.
-keepattributes *Annotation*, InnerClasses
-keepclassmembers @kotlinx.serialization.Serializable class dev.mainstein.openshelf.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
