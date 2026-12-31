// The logic OpenLinux decides on its own, as Kotlin Multiplatform: images, containers, settings,
// PRoot command lines, desktop helpers and the terminal emulator. Nothing here knows Android.
plugins { kotlin("multiplatform") }

kotlin {
    jvm {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    sourceSets {
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}
