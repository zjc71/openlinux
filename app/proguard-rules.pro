# OpenLinux keeps its own rules; Compose and AndroidX ship their own consumer rules.
# Keep the JNI entry points reached from Kotlin.
-keep class org.openlinux.app.Pty { *; }
