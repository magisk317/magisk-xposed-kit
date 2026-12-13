plugins { id("magisk.android.library") }

android {
    namespace = "io.github.magisk317.xposed.install"

    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }
}

dependencies {
    api(project(":magisk-xposed-kit"))
    api(project(":magisk-xposed-kit:logging"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    // Root strategy: `pm install` as uid 0, the only path that neither shows a
    // confirmation UI nor consults the vendor install guard.
    implementation(libs.libsu.core)

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.mockk)
    testRuntimeOnly(libs.junit.platform.launcher)
}