// Draws Haze's Android screens on a computer with Compose for desktop, from the same code the
// app uses (../shared), so they can be checked as pictures without a phone. See ../README.md.
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        // A copy of the AndroidX files Compose for desktop needs, for machines that can't reach
        // Google's Maven repository: -Phaze.deps=<folder> (CI makes the copy, see android.yml).
        val copy = providers.gradleProperty("haze.deps").orNull
        if (copy != null) {
            maven(url = uri(copy)) {
                content { includeGroupByRegex("androidx\\..*") }
            }
        }
        mavenCentral()
        if (copy == null) google()
    }
    versionCatalogs {
        create("libs") { from(files("../gradle/libs.versions.toml")) }
    }
}

rootProject.name = "haze-preview"
