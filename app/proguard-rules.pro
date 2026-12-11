# Encorde R8 / ProGuard rules

# Preserve debugging stack traces and generic/annotation metadata
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,*Annotation*,RuntimeVisibleAnnotations,AnnotationDefault

# App entry points & Android components
-keep class com.example.EncordeApplication { *; }
-keep class com.example.MainActivity { *; }
-keep class com.example.playback.PlaybackService { *; }
-keep class com.example.downloader.EngineDownloadService { *; }

# Strip verbose, debug, and info logs in release builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Media3 (ExoPlayer, MediaSessionService, Extractors, Notification)
-keep class androidx.media3.session.MediaSessionService { *; }
-keep class androidx.media3.session.MediaController { *; }
-keep class androidx.media3.session.DefaultMediaNotificationProvider { *; }
-keep class * extends androidx.media3.session.MediaSessionService { *; }
-keep class * implements androidx.media3.extractor.Extractor {
    public <init>(...);
}
-keep class androidx.media3.exoplayer.DefaultRenderersFactory { *; }
-keep class androidx.media3.exoplayer.audio.DefaultAudioSink { *; }
-keep class androidx.media3.extractor.DefaultExtractorsFactory { *; }
-keep class androidx.media3.extractor.mp3.Mp3Extractor { *; }
-keepclassmembers class androidx.media3.** {
    public <init>(...);
}
-keep class android.media.audiofx.** { *; }

# Room database, DAOs, entities, and query projection POJOs
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class com.example.data.local.PulseWaveDatabase_Impl { *; }
-keep class com.example.data.local.MusicDao_Impl { *; }
-keep class com.example.data.local.PlayEventHistoryRow { *; }

# DataStore Preferences & Protobuf lite
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.MessageLite {
    public static ** parseFrom(...);
    public static ** getDefaultInstance();
}

# Coil image loader & OkHttp
-keep class coil.ImageLoaderFactory { *; }
-keep class * implements coil.ImageLoaderFactory { *; }
-keep class coil.util.** { *; }
-keep class * implements coil.fetch.Fetcher$Factory { *; }
-keep class * implements coil.decode.Decoder$Factory { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Kotlin metadata, reflection, coroutines, and serialization safety
-keep class kotlin.Metadata { *; }
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
-keepclassmembers class kotlinx.coroutines.android.** {
    volatile <fields>;
}
-keep,includedescriptorclasses class com.example.**$$serializer { *; }
-keepclassmembers class com.example.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# ProfileInstaller receiver/initializer
-keep class androidx.profileinstaller.ProfileInstallReceiver { *; }
-keep class androidx.profileinstaller.ProfileInstallerInitializer { *; }

# Built-in youtubedl-android engine
-keep class com.yausername.** { *; }
-keep class org.apache.commons.compress.archivers.zip.** { *; }
