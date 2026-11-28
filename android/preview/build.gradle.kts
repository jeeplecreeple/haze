plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    compilerOptions {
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
    sourceSets {
        main { kotlin.srcDir("../shared/src/main/kotlin") }
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(libs.cmp.material3)
    implementation(libs.haze.core)
    implementation(libs.haze.blur)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.swing)
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
}

// ./gradlew render -Pscreens=home,player   draws screens to build/screens/*.png
tasks.register<JavaExec>("render") {
    mainClass = "haze.preview.RenderKt"
    classpath = sourceSets["main"].runtimeClasspath
    args(providers.gradleProperty("screens").orElse("all").get(), layout.buildDirectory.dir("screens").get().asFile.path)
    jvmArgs("-Djava.awt.headless=true", "-Dskiko.renderApi=SOFTWARE")
}

// What CI copies for machines that can't reach Google's Maven repository (see settings.gradle.kts).
tasks.register("exportAndroidxDeps") {
    val out = layout.buildDirectory.dir("androidx-deps")
    doLast {
        val dest = out.get().asFile
        val configs = listOf("runtimeClasspath", "compileClasspath", "testRuntimeClasspath", "testCompileClasspath")
        val ids = configs.flatMap { name ->
            val incoming = configurations[name].incoming
            incoming.files.files // downloads the jars, not just the metadata
            incoming.resolutionResult.allComponents.mapNotNull { it.id as? ModuleComponentIdentifier }
        }.filter { it.group.startsWith("androidx.") }.toSet()
        val cache = gradle.gradleUserHomeDir.resolve("caches/modules-2/files-2.1")
        ids.forEach { id ->
            val dir = dest.resolve("${id.group.replace('.', '/')}/${id.module}/${id.version}")
            dir.mkdirs()
            cache.resolve("${id.group}/${id.module}/${id.version}").walkTopDown().filter { it.isFile }.forEach { it.copyTo(dir.resolve(it.name), overwrite = true) }
        }
        println("Copied ${ids.size} AndroidX modules to $dest")
    }
}
