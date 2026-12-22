plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.andr3w7911.hitokoma.data.komga"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
}
