// Wear OS companion (Galaxy Watch8 Classic). Same applicationId and signing key as the phone app:
// the Wearable Data Layer only connects apps whose package name and signature match.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "app.storm.watch"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "app.storm"
        minSdk = 30 // Wear OS 3+
        targetSdk = 36
        val code = (project.findProperty("versionCode") as String?)?.toInt() ?: 1
        versionCode = code
        versionName = "0.1.$code"
    }

    val keystoreFile = System.getenv("STORM_KEYSTORE_FILE")
    if (keystoreFile != null) {
        signingConfigs {
            create("storm") {
                storeFile = file(keystoreFile)
                storePassword = System.getenv("STORM_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("STORM_KEY_ALIAS") ?: "storm"
                keyPassword = System.getenv("STORM_KEYSTORE_PASSWORD")
            }
        }
    }
    val stormSigning = signingConfigs.findByName("storm")

    buildTypes {
        debug { stormSigning?.let { signingConfig = it } }
        release {
            isMinifyEnabled = false
            stormSigning?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

dependencies {
    implementation(project(":core"))

    implementation(libs.coroutines.android)
    implementation(libs.coroutines.play.services)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.wear.compose.material3)
    implementation(libs.wear.compose.foundation)
    implementation(libs.play.wearable)
    implementation(libs.wear.tiles)
    implementation(libs.wear.protolayout)
    implementation(libs.wear.protolayout.material3)
    implementation(libs.wear.protolayout.expression)
    implementation(libs.wear.complications)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
