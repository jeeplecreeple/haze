import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// One version for every Haze: the desktop app's Cargo.toml.
val hazeVersion: String = rootDir.resolve("../Cargo.toml").readLines()
    .first { it.startsWith("version = ") }
    .substringAfter('"')
    .substringBefore('"')
val versionNumbers = (hazeVersion.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 } + List(4) { 0 }).take(4)

// Release builds are signed with the key tools/signing_key.py derives from a repository secret.
// Without it (a fork, a local build) they fall back to the debug key.
val signingStore = System.getenv("HAZE_SIGNING_STORE")?.let(::file)?.takeIf { it.exists() }

android {
    namespace = "io.github.jeeplecreeple.haze"
    // Compose 1.13 needs the 37.1 platform (Android 17's first minor update).
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "io.github.jeeplecreeple.haze"
        minSdk = 26
        targetSdk = 36
        versionName = hazeVersion
        versionCode = versionNumbers[0] * 1_000_000 + versionNumbers[1] * 10_000 + versionNumbers[2] * 100 + versionNumbers[3]
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    signingConfigs {
        if (signingStore != null) {
            create("haze") {
                storeFile = signingStore
                storeType = "pkcs12"
                storePassword = System.getenv("HAZE_SIGNING_PASSWORD")
                keyAlias = "haze"
                keyPassword = System.getenv("HAZE_SIGNING_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("haze") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += listOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/versions/9/OSGI-INF/MANIFEST.MF")
        }
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
        optIn.addAll(
            "androidx.compose.foundation.ExperimentalFoundationApi",
            "androidx.compose.foundation.layout.ExperimentalLayoutApi",
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.animation.ExperimentalAnimationApi",
            "androidx.compose.animation.ExperimentalSharedTransitionApi",
            "androidx.compose.ui.ExperimentalComposeUiApi",
            "kotlinx.serialization.ExperimentalSerializationApi",
        )
    }
}

androidComponents {
    onVariants { variant ->
        // The screens and logic shared with the desktop previews (see ../preview).
        variant.sources.kotlin?.addStaticSourceDirectory("../shared/src/main/kotlin")
        // Inter, the same font files as the desktop app.
        variant.sources.assets?.addStaticSourceDirectory("../../assets/fonts")
        // The playback engine, built by cargo-ndk (see ../README.md).
        variant.sources.jniLibs?.addStaticSourceDirectory("build/rustJniLibs")
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.browser)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.haze.core)
    implementation(libs.haze.blur)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
}
