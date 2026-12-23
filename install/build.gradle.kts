plugins {
    id("magisk.android.library")
    id("magisk.maven.publish")
}

android {
    namespace = "io.github.magisk317.xposed.install"

    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }
}

dependencies {
    api(project(":"))
    api(project(":logging"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    // Root strategy: `pm install` as uid 0, the only path that neither shows a
    // confirmation UI nor consults the vendor install guard.
    implementation(libs.libsu.core)

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.mockk)
    testRuntimeOnly(libs.junit.platform.launcher)
}