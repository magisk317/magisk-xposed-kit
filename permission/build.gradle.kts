plugins {
    id("magisk.android.library")
    id("magisk.maven.publish")
}

android {
    namespace = "io.github.magisk317.xposed.permission"
}

dependencies {
    implementation(libs.androidx.core.ktx)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}
