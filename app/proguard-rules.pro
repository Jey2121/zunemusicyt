# ==============================================================================
# Zune Music — Reglas R8 / ProGuard para compilación Release endurecida
# ==============================================================================

# 1. Metadatos de depuración, genéricos y anotaciones en tiempo de ejecución
-keepattributes SourceFile,LineNumberTable
-keepattributes Signature,InnerClasses,EnclosingMethod
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault
-renamesourcefileattribute SourceFile

# 2. kotlinx.serialization (DTOs de red/caché y rutas type-safe de Navigation Compose)
-keepattributes *Annotation*
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.**$$serializer { *; }
-keepclassmembers class com.example.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep @kotlinx.serialization.Serializable class com.example.** { *; }
-keepclassmembers class * {
    @kotlinx.serialization.SerialName <fields>;
}

# 3. Room (Database, Entities, DAOs, Relations y migraciones)
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class com.example.data.local.database.** { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keepclassmembers class * {
    @androidx.room.TypeConverter <methods>;
}

# 4. DataStore Preferences y modelos de preferencias
-keep class com.example.data.local.preferences.** { *; }

# 5. Media3 / ExoPlayer / ZunePlaybackService / ZuneSpectrumAudioProcessor
-keep class com.example.playback.ZunePlaybackService { *; }
-keep class com.example.audio.ZuneSpectrumAudioProcessor { *; }
-keep class com.example.audio.AudioSpectrumSnapshot { *; }
-keepclassmembers class * extends androidx.media3.common.audio.BaseAudioProcessor {
    <init>(...);
}

# 6. Google Cast (instanciado por reflexión desde AndroidManifest.xml)
-keep class com.example.playback.ZuneCastOptionsProvider { *; }
-keep class * implements com.google.android.gms.cast.framework.OptionsProvider {
    public <init>();
    <methods>;
}

# 7. WebView @JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# 8. Hilt / Dagger ViewModels y Application
-keep class com.example.ZuneApplication { *; }
-keep @dagger.hilt.android.lifecycle.HiltViewModel class * { *; }

# 9. NewPipeExtractor / Rhino JS engine (extracción de streams YouTube)
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-keep class org.schabi.newpipe.extractor.** { *; }
-dontwarn org.mozilla.javascript.**
-dontwarn org.jsoup.**
-dontwarn org.schabi.newpipe.**

# 10. InnerTubeX & QuackJS (resolución de streams, cipher y modelos de serialización)
-keep class com.metrolist.innertubex.** { *; }
-keep class com.metrolist.quackjs.** { *; }
-dontwarn com.metrolist.innertubex.**
-dontwarn com.metrolist.quackjs.**

# 11. OkHttp / Ktor / Coil 3 — dependencias opcionales de JVM no presentes en Android
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn io.ktor.**
-dontwarn coil3.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn org.slf4j.**
-dontwarn javax.annotation.**
-dontwarn java.lang.invoke.**
