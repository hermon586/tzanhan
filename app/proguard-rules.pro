-keepattributes InnerClasses,EnclosingMethod,Signature,*Annotation*,Exceptions

# WebRTC & Chromium jni_zero: libjingle_peerconnection_so.so resolves org.webrtc.*
# and org.jni_zero.JniZero via JNI during JNI_OnLoad and native callbacks.
-keep class org.webrtc.** { *; }
-keepclassmembers class org.webrtc.** { *; }
-keep class org.jni_zero.** { *; }
-keepclassmembers class org.jni_zero.** { *; }
-keep class J.N { *; }
-keepclassmembers class * {
    @org.webrtc.CalledByNative <methods>;
    @org.jni_zero.CalledByNative <methods>;
    @org.jni_zero.AccessedByNative <fields>;
}
-dontwarn org.webrtc.**
-dontwarn org.jni_zero.**

# Shizuku UserService (instantiated via reflection in UID 2000 app_process) and AIDL IPC.
-keep class io.github.colonelpanic8.freefall.control.ShizukuControlUserService { *; }
-keep class io.github.colonelpanic8.freefall.control.IDeviceControl** { *; }
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }

# Keep @Serializable companions/serializers if used.
-keep,includedescriptorclasses class io.github.colonelpanic8.freefall.**$$serializer { *; }
-keepclassmembers class io.github.colonelpanic8.freefall.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.colonelpanic8.freefall.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
