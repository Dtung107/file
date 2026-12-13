# ProGuard / R8 release rules for File Manager Pro

# Preserve stack trace line numbers (de-obfuscated via mapping.txt in Play Console)
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Keep JNI native methods and classes for Zstandard (zstd-jni)
-keep class com.github.luben.zstd.** { *; }
-dontwarn com.github.luben.zstd.**

# Keep archive & compression library internals used reflectively
-keep class net.lingala.zip4j.** { *; }
-keep class org.apache.commons.compress.** { *; }
-keep class org.tukaani.xz.** { *; }
-dontwarn org.apache.commons.compress.**
-dontwarn org.tukaani.xz.**
-dontwarn java.lang.instrument.**
-dontwarn javax.naming.**
-dontwarn org.bouncycastle.**
-dontwarn org.brotli.**
-dontwarn com.github.luben.**
