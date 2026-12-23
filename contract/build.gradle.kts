plugins {
    id("magisk.kotlin.library")
    id("magisk.maven.publish")
}

dependencies {
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}
