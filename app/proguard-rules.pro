# Basic ProGuard/R8 keep rules for GDrive Player
-keepattributes Signature,InnerClasses,EnclosingMethod

# Keep app data models and Media3 session service
-keep class com.gdriveplayer.model.** { *; }
-keep class com.gdriveplayer.player.AudioPlaybackService { *; }

# Suppress harmless warnings from optional OkHttp / Conscrypt references
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
