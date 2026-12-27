# Keep TDLib and libtorrent4j JNI bindings intact.
-keep class org.drinkless.tdlib.** { *; }
-keep class org.libtorrent4j.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Room entities and DAOs.
-keep class com.streamrelay.torrent.data.local.** { *; }

# kotlinx.serialization metadata.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.streamrelay.torrent.core.pipeline.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class com.streamrelay.torrent.core.player.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class org.jsoup.** { *; }
