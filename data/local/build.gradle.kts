plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.andr3w7911.hitokoma.data.local"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
}
