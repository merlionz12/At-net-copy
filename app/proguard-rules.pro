# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Keep V2Ray / Xray Go-mobile JNI bindings and JSch SSH2 engine classes for release AAB builds
-keep class libv2ray.** { *; }
-keep class go.** { *; }
-keep class com.jcraft.jsch.** { *; }
-keep class com.v2ray.ang.service.TProxyService { *; }
-dontwarn org.bouncycastle.**
-dontwarn org.ietf.jgss.**

