# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.kts.

# ML Kit 规则
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.** { *; }

# CameraX 规则
-keep class androidx.camera.** { *; }

# 保留 data classes
-keep class com.lenslingo.app.data.** { *; }

# 不混淆 Kotlin 协程
-keepclassmembers class kotlinx.coroutines.** { *; }
