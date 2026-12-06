pluginManagement {
    resolutionStrategy {
        eachPlugin {
            val regex = "com.android.(library|application)".toRegex()
            if (regex matches requested.id.id) {
                useModule("com.android.tools.build:gradle:${requested.version}")
            }
        }
    }
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
        maven(url = "https://www.jitpack.io")
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    versionCatalogs {
        create("kotlinx") {
            from(files("gradle/kotlinx.versions.toml"))
        }
        create("androidx") {
            from(files("gradle/androidx.versions.toml"))
        }
        create("compose") {
            from(files("gradle/compose.versions.toml"))
        }
    }
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        // Maven Central rate-limits GitHub Actions' shared runner IPs: two Build & Test runs on
        // 2026-11-30 lost the Robolectric nativeruntime jar to a 429 from repo.maven.apache.org
        // and the unit-test job died on dependency resolution, twice in a row. Route the
        // Robolectric artifacts through Google's mirror of Maven Central so the flaky host is
        // out of the path for the dependency that actually breaks CI.
        exclusiveContent {
            forRepository {
                maven("https://maven-central.storage-download.googleapis.com/maven2") {
                    name = "GoogleMavenCentralMirror"
                }
            }
            filter {
                includeGroup("org.robolectric")
            }
        }
        mavenCentral()
        google()
        maven(url = "https://www.jitpack.io")
    }
}

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

rootProject.name = "Ephyra"
include(":app")
include(":core-metadata")
include(":core:archive")
include(":core:common")
include(":core:domain")
include(":core:data")
include(":core:download")
include(":feature:browse")
include(":feature:category")
include(":feature:download")
include(":feature:history")
include(":feature:library")
include(":feature:manga")
include(":feature:migration")
include(":feature:more")
include(":feature:reader")
include(":feature:player")
include(":feature:security")
include(":feature:settings")
include(":feature:settings-ui")
include(":feature:stats")
include(":feature:upcoming")
include(":feature:updates")
include(":feature:webview")
include(":presentation-core")
include(":presentation-designsystem")
include(":presentation-widget")
include(":source-api")
include(":source-bridge")
include(":source-local")
include(":telemetry")
