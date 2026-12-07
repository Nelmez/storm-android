// AGP 9 compiles Kotlin itself ("built-in Kotlin"), so there is no org.jetbrains.kotlin.android plugin here.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "app.storm"
    // Compose 1.13 needs Android API 37.1 (a minor SDK release).
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "app.storm"
        minSdk = 26
        targetSdk = 37
        // CI passes -PversionCode=<run number>, which is also the release tag (v0.1.<n>); the in-app updater compares against it.
        val code = (project.findProperty("versionCode") as String?)?.toInt() ?: 1
        versionCode = code
        versionName = "0.1.$code"
    }

    // One fixed key for every build, so a new APK installs over the old one and keeps your data.
    // The passwords are not secret on purpose: the keystore is in this private repo. If the repo is ever
    // made public, make a new key and move it into GitHub Actions secrets.
    signingConfigs {
        create("storm") {
            storeFile = file("storm.keystore")
            storePassword = "storm-sideload"
            keyAlias = "storm"
            keyPassword = "storm-sideload"
        }
    }

    buildTypes {
        debug { signingConfig = signingConfigs.getByName("storm") }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("storm")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }
}

dependencies {
    implementation(project(":core"))

    implementation(libs.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.work.runtime)
}
