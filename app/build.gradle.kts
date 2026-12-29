plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.aboutlibraries.android)
}

android {
    namespace = "io.github.andr3w7911.hitokoma"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "io.github.andr3w7911.hitokoma"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        debug { applicationIdSuffix = ".debug" } // To have it next to a release, which is signed with another key.
        release { optimization { enable = true } }
    }

    // One APK for each processor type, because ONNX Runtime takes 26 to 45 MB for each. They share a version code.
    // Not x86: only old emulators use it. An app bundle for Google Play can't be built like this. It needs the splits
    // turned off, and the same types in `ndk.abiFilters`.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    buildFeatures { compose = true }
    lint { checkDependencies = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.jvmArgs("--enable-native-access=ALL-UNNAMED") } // Robolectric loads native code.
    }
}

// Lists the libraries for the screen with their licenses.
aboutLibraries {
    offlineMode = true // The texts are in the folder below. Otherwise each build would download them.
    collect { configPath = file("licenses") }
}

dependencies {
    implementation(project(":data:komga"))
    implementation(project(":data:local"))
    implementation(project(":reader"))
    implementation(project(":detection"))

    implementation(libs.aboutlibraries.core)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.ktor)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.androidx.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.client.okhttp)

    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.androidx.espresso.core)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.junit)
    testImplementation(platform(libs.koin.bom))
    testImplementation(libs.koin.test)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.robolectric)
}
