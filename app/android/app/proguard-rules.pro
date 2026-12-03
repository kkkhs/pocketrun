# PocketRun pure-native Jetpack Compose R8 rules

# Launched via app_process under UID 2000 shell backend
-keep class io.github.kkkhs.pocketrun.PrivilegedBackendMain {
    public static void main(java.lang.String[]);
}
-keep class io.github.kkkhs.pocketrun.IPrivilegedBackend** { *; }

# JNI entrypoints
-keep class io.github.kkkhs.pocketrun.AtomicSamplePublisher { *; }
-keep class io.github.kkkhs.pocketrun.PtyNative { *; }
-keep class moe.shizuku.manager.adb.AdbPairingClient { *; }

# Conscrypt TLS & BouncyCastle X.509 cert signing for wireless ADB
-keep class org.conscrypt.** { *; }
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**

# Anthropic Java SDK (Jackson serialization for Messages API)
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class com.anthropic.core.** { *; }
-keep class com.anthropic.models.messages.** { *; }
-keep class com.anthropic.errors.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-dontwarn com.anthropic.**
-dontwarn com.fasterxml.jackson.**
-dontwarn javax.xml.**
-dontwarn java.lang.invoke.**
-dontwarn org.slf4j.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn com.google.auto.value.**
-dontwarn io.opentelemetry.**
-dontwarn com.github.victools.**
-dontwarn java.lang.reflect.AnnotatedType
-dontwarn java.lang.reflect.AnnotatedParameterizedType
