# Keep TDLib and libtorrent4j JNI bindings intact.
-keep class org.drinkless.tdlib.** { *; }
-keep class org.libtorrent4j.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Room entities and DAOs.
-keep class com.streamrelay.torrent.data.local.** { *; }

# kotlinx.serialization metadata and generated serializers.
-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.**
-keepclassmembers class com.streamrelay.torrent.core.pipeline.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class com.streamrelay.torrent.core.player.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.streamrelay.torrent.core.pipeline.ChunkManifest$$serializer { *; }
-keep,includedescriptorclasses class com.streamrelay.torrent.core.player.*$$serializer { *; }
-keep @kotlinx.serialization.Serializable class com.streamrelay.torrent.** { *; }

# Jsoup HTML parser.
-keep class org.jsoup.** { *; }

# Strip Android debug/info/verbose logging calls in release builds.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
