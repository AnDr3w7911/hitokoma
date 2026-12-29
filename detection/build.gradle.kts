plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.andr3w7911.hitokoma.detection"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        consumerProguardFiles("consumer-rules.pro")
    }
    testOptions {
        unitTests.isReturnDefaultValues = true // `Os.setenv` only works on Android, so the tests get this from here.
        unitTests.all { test ->
            test.environment("ORT_DISABLE_TELEMETRY", "1")
            test.jvmArgs("--enable-native-access=ALL-UNNAMED") // ONNX Runtime is native code.
            test.systemProperty("java.io.tmpdir", test.temporaryDir) // On Windows, it leaves a copy of itself there.
            test.doFirst { temporaryDir.listFiles()?.forEach { it.deleteRecursively() } }
            for (name in listOf("models", "pages")) {
                val folder = providers.gradleProperty(name).orNull?.let(rootDir::resolve)
                test.systemProperty(name, folder ?: "")
                test.inputs.files(listOfNotNull(folder)) // Runs again if a file in it changes.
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
