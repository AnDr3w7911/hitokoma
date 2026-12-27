pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
    }
}

// GitHub's code scan only sees code that's compiled while it runs. It would miss anything that comes from the cache.
buildCache {
    local { isEnabled = !providers.environmentVariable("CODEQL_ACTION_VERSION").isPresent }
}

rootProject.name = "hitokoma"

include(
    ":app",
    ":data:komga",
    ":data:local",
    ":reader",
    ":detection",
)
