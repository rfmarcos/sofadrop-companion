# Conscrypt (JNI + reflection)
-keep class org.conscrypt.** { *; }
-dontwarn org.conscrypt.**
-dontwarn dalvik.system.**
-dontwarn libcore.io.**

# BouncyCastle (JCA providers + reflection)
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**

# libadb-android
-keep class io.github.muntashirakon.adb.** { *; }
-dontwarn io.github.muntashirakon.adb.**
