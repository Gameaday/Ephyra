pluginManagement {
    repositories {
        // Mirror-first dependency resolution: Google's mirror of Maven Central is
        // tried before the real repositories, keeping Maven Central's rate limiting of
        // GitHub Actions' shared runner IPs (HTTP 429) out of the failure path. The
        // real repositories stay in the list as fallbacks: Gradle falls through on a
        // mirror miss, so freshly published artifacts that briefly lag the mirror still
        // resolve. This block governs :buildSrc's own plugin/buildscript classpath -
        // where the 2026-12-09 nightly died (kotlin-stdlib / kotlin-gradle-plugin
        // 2.4.21 POMs, 429 via plugins.gradle.org -> repo.maven.apache.org) - a path
        // the root settings.gradle.kts routing never covered.
        maven("https://maven-central.storage-download.googleapis.com/maven2") {
            name = "GoogleMavenCentralMirror"
        }
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

rootProject.name = "ephyra-build-logic"

dependencyResolutionManagement {
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
        create("androidx") {
            from(files("../gradle/androidx.versions.toml"))
        }
        create("kotlinx") {
            from(files("../gradle/kotlinx.versions.toml"))
        }
        create("compose") {
            from(files("../gradle/compose.versions.toml"))
        }
    }
}
