plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.andr3w7911.hitokoma.detection"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
    testOptions {
        unitTests.isReturnDefaultValues = true // `Os.setenv` only works on Android, so the tests get this from here.
        unitTests.all {
            it.environment("ORT_DISABLE_TELEMETRY", "1")
            it.systemProperty("models", providers.gradleProperty("models").getOrElse(""))
            it.systemProperty("pages", providers.gradleProperty("pages").getOrElse(""))
            it.jvmArgs("--enable-native-access=ALL-UNNAMED") // ONNX Runtime is native code.
        }
    }
}

dependencies {
    implementation(libs.coroutines.core)
    implementation(libs.onnxruntime.android)

    testImplementation(libs.coroutines.test)
    testImplementation(libs.junit)
    testImplementation(libs.onnxruntime.jvm) // The same classes, with native code for a computer.
}
