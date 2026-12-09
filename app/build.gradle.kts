// AGP 9 compiles Kotlin itself ("built-in Kotlin"), so there is no org.jetbrains.kotlin.android plugin here.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.roborazzi)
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

    // Release signing key: never in the repo. CI decodes it from GitHub Actions secrets and passes the path and
    // password in the environment (see .github/workflows/build.yml). Without them (a local build) Android's own
    // debug key is used, which can't install over a CI-signed build.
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
        // The phone gets the release build: R8-optimised and not debuggable, which makes Compose several times
        // faster than the debug build (that's what made tab switching laggy before v0.1.29).
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            stormSigning?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }

    lint { checkReleaseBuilds = false }

    // Screenshot tests (Robolectric + Roborazzi) need the real resources, fonts included.
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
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
    implementation(libs.play.wearable)
    implementation(libs.coroutines.play.services)
    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
