# Keep Kotlin & Compose annotations and metadata cleanly for R8 full mode
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations
-keep class kotlin.Metadata { *; }
-dontwarn kotlin.Metadata

# Data models & Parcelables
-keep class com.fmmusic.client.model.** { *; }
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}

# InnerTubeX & kotlinx.serialization
-keep class com.metrolist.innertubex.** { *; }
-keepclassmembers class com.metrolist.innertubex.** { *; }
-keepattributes *Annotation*,InnerClasses
-dontnote kotlinx.serialization.SerializationKt
-keep,includedescriptorclasses class com.metrolist.innertubex.**$$serializer { *; }
-keepclassmembers class com.metrolist.innertubex.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.** { *; }
-dontwarn kotlinx.serialization.**

# Ktor + OkHttp + Okio
-keep class io.ktor.** { *; }
-dontwarn io.ktor.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.slf4j.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn java.lang.invoke.**
-dontwarn javax.naming.**
-dontwarn android.os.ext.**

# Media3 / ExoPlayer
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**
-keep class androidx.palette.** { *; }

# Keep Broadcast / Service / Activity entrypoints referenced by Manifest
-keep public class com.fmmusic.client.MainActivity
-keep public class com.fmmusic.client.MusicApplication
-keep public class com.fmmusic.client.playback.PlaybackService
