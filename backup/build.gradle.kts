plugins {
    id("magisk.android.library")
    id("magisk.maven.publish")
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.magisk317.xposed.backup"
}

dependencies {
    implementation(project(":logging"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
}
