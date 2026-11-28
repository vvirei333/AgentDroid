# UniFFI uses JNA; keep native-backed classes intact.
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
# UniFFI generated bindings.
-keep class uniffi.** { *; }
