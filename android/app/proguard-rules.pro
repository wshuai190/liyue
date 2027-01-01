# yt-dlp's wrapper reads JSON into these classes by their names.
-keep class com.yausername.youtubedl_android.** { *; }
-keep class com.fasterxml.jackson.databind.ObjectMapper { public *; }
# The library that unpacks Python creates these by reflection.
-keep class * implements org.apache.commons.compress.archivers.zip.ZipExtraField { <init>(); }
-dontwarn com.fasterxml.jackson.**
-dontwarn java.beans.**
-dontwarn org.slf4j.**
# Readable crash reports; the names themselves need no hiding in an open-source app.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable
