plugins {
    id("magisk.android.library")
    id("magisk.maven.publish")
}

android { namespace = "io.github.magisk317.xposed.runtime" }

dependencies {
    api(project(":logging"))
    api(project(":contract"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}
