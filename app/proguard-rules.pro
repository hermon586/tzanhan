-keepattributes InnerClasses,EnclosingMethod,Signature,*Annotation*

-keep class org.webrtc.** { *; }
-keepclassmembers class org.webrtc.** { *; }
-keepclassmembers class * {
    @org.webrtc.CalledByNative <methods>;
}
-dontwarn org.webrtc.**

-keep class io.github.colonelpanic8.freefall.control.ShizukuControlUserService { *; }
-keep class io.github.colonelpanic8.freefall.control.IDeviceControl** { *; }

-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
