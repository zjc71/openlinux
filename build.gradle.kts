// OpenLinux: an Android app that runs ARM64 Linux distributions without root or a virtual machine.
plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.multiplatform") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}

// Nothing built lies among the sources.
allprojects { layout.buildDirectory.set(rootDir.resolve("build/gradle/$name")) }
