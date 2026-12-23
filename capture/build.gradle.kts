plugins {
    id("magisk.android.library")
    id("magisk.maven.publish")
}

android {
    namespace = "io.github.magisk317.xposed.capture"
}

dependencies {
    implementation(project(":"))
    api(project(":runtime"))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}
