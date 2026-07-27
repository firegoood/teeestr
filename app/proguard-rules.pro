# ---------------------------------------------------------------------------
# R8 rules for Sect Stream.
#
# Full mode is enabled (android.enableR8.fullMode=true). Rules are kept minimal and specific:
# broad -keep rules defeat the point of shrinking.
# ---------------------------------------------------------------------------

# --- kotlinx.serialization -------------------------------------------------
# Serializers are generated as companions and looked up reflectively by name.
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepclassmembers class <2>$<3> {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Navigation 3 keys are serialized into the saved back stack.
-keep,includedescriptorclasses class ir.sectstream.navigation.**$$serializer { *; }
-keepclassmembers class ir.sectstream.navigation.** {
    *** Companion;
}

# --- Room ------------------------------------------------------------------
# Generated implementations are instantiated reflectively by Room.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep @androidx.room.Entity class * { *; }
-dontwarn androidx.room.paging.**

# --- Hilt / Dagger ---------------------------------------------------------
-keep,allowobfuscation @interface dagger.hilt.**
-keep class dagger.hilt.internal.aggregatedroot.codegen.** { *; }

# --- OkHttp / Okio ---------------------------------------------------------
# Optional platform integrations that are absent at runtime on Android.
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn java.lang.instrument.**
-dontwarn sun.misc.**

# --- Jsoup -----------------------------------------------------------------
-dontwarn org.jsoup.**
-keep class org.jsoup.nodes.** { *; }

# --- Media3 ----------------------------------------------------------------
# Renderers and extractors are discovered reflectively.
-keep class androidx.media3.exoplayer.** { *; }
-dontwarn androidx.media3.**

# --- Coil ------------------------------------------------------------------
-dontwarn coil3.**

# --- WorkManager -----------------------------------------------------------
-keep class * extends androidx.work.ListenableWorker { <init>(...); }

# --- Diagnostics -----------------------------------------------------------
# Keep source file names and line numbers for readable crash reports, but rename the file
# attribute so the original paths are not exposed.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations

# --- Logging ---------------------------------------------------------------
# Release logging is minimal: strip debug/verbose calls entirely. This also removes any
# accidental debug log that might otherwise carry a redacted-but-still-noisy URL summary.
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
}
