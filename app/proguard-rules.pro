# UniFFI uses JNA; keep native-backed classes intact.
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
# UniFFI generated bindings.
-keep class uniffi.** { *; }
# Please add these rules to your existing keep rules in order to suppress warnings.
# This is generated automatically by the Android Gradle plugin.
-dontwarn java.awt.Component
-dontwarn java.awt.GraphicsEnvironment
-dontwarn java.awt.HeadlessException
-dontwarn java.awt.Window# JNA AWT references are desktop-only; Android never loads those paths.
