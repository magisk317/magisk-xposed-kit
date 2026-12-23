import org.gradle.api.initialization.resolve.RepositoriesMode

// Artifact-first Wave 1: magisk-xposed-kit builds and publishes standalone.
// The magisk.* convention plugins resolve as artifacts from the
// magisk-build-logic project's GitLab Maven package registry (public project;
// anonymous reads need no credentials). Escape hatch for kit-side
// development: -PbuildLogicSource=true restores the composite build over a
// manual clone of shared/magisk-build-logic placed at build-logic/;
// -PbuildLogicVersion pins a different artifact version for smoke tests.
// Consumers no longer include these modules in their own builds; they depend
// on the published io.github.magisk317.kit artifacts instead.
pluginManagement {
    // Read inside the block on purpose: pluginManagement is evaluated before
    // the rest of the settings script, so script-level vals are out of scope.
    val buildLogicSource = providers.gradleProperty("buildLogicSource").orNull?.toBoolean() == true
    val buildLogicVersion = providers.gradleProperty("buildLogicVersion").getOrElse("1.1.0")
    if (buildLogicSource) {
        includeBuild("build-logic")
    } else {
        repositories {
            // GitLab Maven package registry of magisk3171/shared/magisk-build-logic.
            maven("https://gitlab.com/api/v4/projects/83955125/packages/maven")
        }
        resolutionStrategy {
            eachPlugin {
                if (requested.id.id.startsWith("magisk.")) {
                    useVersion(buildLogicVersion)
                }
            }
        }
    }
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io") {
            name = "JitPack"
            content {
                includeGroupByRegex("com\\.github\\..*")
            }
        }
    }
}

rootProject.name = "magisk-xposed-kit"
include(
    ":backup",
    ":backup-webdav",
    ":capability",
    ":capture",
    ":contract",
    ":diagnostics",
    ":install",
    ":keepalive",
    ":logging",
    ":permission",
    ":runtime",
    ":service",
)
