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

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile
# tun2socks (gomobile): the native library calls these classes through JNI,
# so R8 must keep them as they are. The AAR ships the same rules; they are
# repeated here so the app does not depend on that.
-keep class go.** { *; }
-keep class engine.** { *; }

# Keep line numbers so crash reports from the minified release can be read.
-keepattributes SourceFile,LineNumberTable
