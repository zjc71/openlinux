plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val out = rootDir.resolve("build")

android {
    namespace = "org.openlinux.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "org.openlinux.app"
        minSdk = 31
        targetSdk = 34
        versionCode = 12
        versionName = "1.3.8"
        ndk { abiFilters += "arm64-v8a" }
    }

    // The key the app on the phone was signed with. build.sh sets these variables.
    signingConfigs {
        create("own") {
            val pass = System.getenv("OPENLINUX_KEY_PASS") ?: "android"
            storeFile = file(System.getenv("OPENLINUX_KEY") ?: out.resolve("debug.jks").path)
            storePassword = pass
            keyPassword = pass
            keyAlias = System.getenv("OPENLINUX_KEY_ALIAS") ?: "openlinux"
        }
    }

    buildTypes {
        configureEach {
            signingConfig = signingConfigs["own"]
            // Kept off: the APK carries PRoot, loaders and loadable native libraries whose
            // names and sections R8 must not touch. Compose itself is small enough here.
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    // build/jni: libproot.so, its two helpers, the loader and libolpty.so
    // build/assets: overlay.pack (guest helper scripts, gzip-compressed tar)
    sourceSets["main"].apply {
        jniLibs.directories.add(out.resolve("jni").path)
        assets.directories.add(out.resolve("assets").path)
    }

    packaging {
        jniLibs {
            // Executables in nativeLibraryDir have to be real files on disk, not pages of the APK.
            useLegacyPackaging = true
            // Do not let AGP strip PRoot, its loaders or the libraries they link against.
            keepDebugSymbols += "**/*.so"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources { generateLocaleConfig = true }
    lint { checkReleaseBuilds = false; abortOnError = false }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.foundation.ExperimentalFoundationApi",
            "androidx.compose.foundation.layout.ExperimentalLayoutApi",
        )
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    // Archives: rootfs tarballs come as .tar.gz (Ubuntu, Alpine, Arch) or .tar.xz (Debian).
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("org.tukaani:xz:1.10")
    testImplementation("junit:junit:4.13.2")
}
