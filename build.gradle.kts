import dev.detekt.gradle.extensions.DetektExtension

plugins {
    id("magisk.android.library")
    id("magisk.maven.publish")
    // Pin the KMP plugin versions for the modules that request them by
    // catalog alias: the magisk conventions put kotlin-gradle-plugin and AGP
    // on the root script classpath without version descriptors, so a
    // versioned request later would be refused ("already on the classpath
    // with an unknown version"). Declaring the markers here, apply false, is
    // the same pinning HyperFusion uses on its root.
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.android.kotlin.multiplatform.library) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.detekt) apply false
    id("magisk.maintenance")
}

// The kit family group is pinned once here; the magisk.maven.publish
// convention only names artifacts, never the family.
group = "io.github.magisk317.kit"
allprojects { group = "io.github.magisk317.kit" }

android {
    namespace = "io.github.magisk317.xposed"

    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }
}

dependencies {
    api(project(":logging"))
    compileOnly(libs.libxposed.api)
    compileOnly(libs.androidx.annotation)
    testImplementation(libs.libxposed.api)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// detekt self-hosting (Wave 1): while the kit was a gitlink, every consumer
// ran detekt over these sources with its own config; standalone, the kit CI
// must carry the gate or the coverage silently disappears. Wiring matches
// the HyperFusion/XposedSmsCode consumer configuration (same config file).
val catalog = libs

// The gate must reach every plugin family: the AGP modules take the plain
// `detekt` task, the KMP modules (com.android.kotlin.multiplatform.library
// is a different plugin id) expose per-source-set detekt tasks only when the
// plugin is applied here, and the bare `detekt` invocation in CI silently
// skips them otherwise (detekt-NO-SOURCE drift found 2026-12-24).
fun Project.applyKitDetekt() {
    apply(plugin = "dev.detekt")
    extensions.configure<DetektExtension> {
        autoCorrect = true
        parallel = true
        buildUponDefaultConfig = false
        config.setFrom(files("${rootProject.projectDir}/config/detekt/detekt.yml"))
    }
    dependencies {
        "detektPlugins"(catalog.detekt.rules.ktlint)
    }
    // detekt derives --jvm-target only from a KotlinJvmCompile task it can
    // see; AGP's built-in Kotlin exposes none, so pin the analysis target
    // to the bytecode this project emits (detekt's bundled rules allow
    // targets up to 28).
    tasks.withType<dev.detekt.gradle.Detekt>().configureEach {
        jvmTarget.set(catalog.versions.javaBytecode.get())
    }
    tasks.withType<dev.detekt.gradle.DetektCreateBaselineTask>().configureEach {
    jvmTarget.set(catalog.versions.javaBytecode.get())
    }
}
subprojects {
    pluginManager.withPlugin("com.android.library") { applyKitDetekt() }
    pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") { applyKitDetekt() }
    pluginManager.withPlugin("org.jetbrains.kotlin.jvm") { applyKitDetekt() }
}
