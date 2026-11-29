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

# Optional tool modules are discovered by class NAME at runtime:
#   Class.forName("app.agentdroid.tools.fs.FsToolsProvider").getDeclaredField("INSTANCE")
# R8 cannot see those references, so without these rules a release build ships
# with get_device_info only (found in 0.1.1: release APK silently lost fs/termux
# tools while the debug build had them). Keep names AND members.
-keep class app.agentdroid.tools.fs.** { *; }
-keep class app.agentdroid.tools.termux.** { *; }
-keep class app.agentdroid.tools.accessibility.** { *; }
