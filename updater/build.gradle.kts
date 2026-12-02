import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

/**
 * NorthEast Updater: the only NorthEast app allowed on the internet. Once a day it checks the
 * release list on the repo's `updates` branch, and installs newer NorthEast builds signed with the same key. See docs/UPDATES.md.
 * Release builds are unsigned here and signed on your own computer (tools/sign-release.sh).
 */
android {
    namespace = "com.northeast.updater"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.northeast.updater"
        minSdk = 28
        targetSdk = 35
        versionCode = 2
        versionName = "1.0.1"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    testImplementation(libs.junit)
}
