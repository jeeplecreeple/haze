// Haze for Android. Builds in CI (see .github/workflows/android.yml) or Android Studio; the
// playback engine in core/ is built separately with cargo-ndk first (see README.md).
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "haze-android"
include(":app")
