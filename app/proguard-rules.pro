# Keep stack traces and error messages readable for personal sideload diagnostics
-dontobfuscate
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,AnnotationDefault

# youtubedl-android and ALL transitive libraries using reflection (ZipExtraField, Jackson, IO)
-keep class com.yausername.** { *; }
-keep class org.apache.commons.compress.** { *; }
-keep class org.apache.commons.io.** { *; }
-keep class com.fasterxml.jackson.** { *; }

-dontwarn com.fasterxml.jackson.**
-dontwarn org.apache.commons.compress.**
-dontwarn org.apache.commons.io.**
-dontwarn org.codehaus.mojo.**
-dontwarn org.tukaani.xz.**

# Room entities and database
-keep class com.clipvault.app.data.DownloadEntity { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

# Keep coroutines debug exclusions clean
-dontwarn kotlinx.coroutines.debug.**
