# Conserva la información de tipos genéricos que usan algunas librerías
-keepattributes Signature
-keepattributes *Annotation*

# Quita el aviso «You are using a fake version of the app» de Fossify Commons
-assumenosideeffects class org.fossify.commons.extensions.ActivityKt {
    void showModdedAppWarning(org.fossify.commons.activities.BaseSimpleActivity);
}

# Tesseract (lectura de fotos): el código nativo llama a estas clases por su nombre
-keep class com.googlecode.tesseract.android.** { *; }
-keep class com.googlecode.leptonica.android.** { *; }

# PdfBox (texto de los PDF): carga recursos y clases por su nombre; el decodificador JPEG 2000 es opcional
-keep class com.tom_roush.** { *; }
-dontwarn com.gemalto.jp2.**
-dontwarn com.tom_roush.**

# OkHttp (sincronización WebDAV): clases opcionales de otras plataformas que no están en Android
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
