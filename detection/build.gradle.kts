plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.andr3w7911.hitokoma.detection"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
    testOptions {
        unitTests.isReturnDefaultValues = true // `Os.setenv` only works on Android, so the tests get this from here.
        unitTests.all { test ->
            test.environment("ORT_DISABLE_TELEMETRY", "1")
            test.jvmArgs("--enable-native-access=ALL-UNNAMED") // ONNX Runtime is native code.
            for (name in listOf("models", "pages")) {
                val folder = providers.gradleProperty(name)
                test.systemProperty(name, folder.getOrElse(""))
                test.inputs.files(folder.map { listOf(it) }.orElse(emptyList())) // Runs again if a file in it changes.
            }
        }
    }
}

dependencies {
    api(libs.coroutines.core)
    implementation(libs.onnxruntime.android)

    testImplementation(libs.coroutines.test)
    testImplementation(libs.junit)
    testImplementation(libs.onnxruntime.jvm) // The same classes, with native code for a computer.
}
