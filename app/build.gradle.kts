plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

base { archivesName.set("Zeta") }

android {
    namespace = "app.zeta"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.zeta"
        minSdk = 24
        targetSdk = 36
        versionCode = 11
        versionName = "3.0.1"
    }

    signingConfigs {
        create("release") {
            // Same keystore as build.sh; replace with your own for distribution.
            storeFile = rootProject.file("keystore/release.jks")
            storePassword = System.getenv("KS_PASS") ?: "zeta-release"
            keyAlias = "zeta"
            keyPassword = System.getenv("KS_PASS") ?: "zeta-release"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Use the bundled key if present (same signature as the prebuilt APK → in-place updates work).
            if (rootProject.file("keystore/release.jks").exists()) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures { buildConfig = false }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11) }
}

dependencies {
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // No Xposed / LSPosed dependency: Zeta never hooks or modifies the Discord app.
}
