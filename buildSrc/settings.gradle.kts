pluginManagement {
    repositories {
        // AndroidX/AGP artifacts are published ONLY to Google's Maven repository, never
        // to Maven Central. Route them exclusively to google() so they never touch
        // Central at all: on 2026-12-09 a 429 from repo.maven.apache.org failed
        // :source-api's resolution of androidx.activity:activity:1.7.0 - an artifact
        // Central does not even host - because the Central mirror cannot serve it and
        // mavenCentral() sat before google() in the lookup order.
        // Content filters rather than exclusiveContent: Gradle 9 forbids declaring
        // buildscript.repositories (buildSrc needs one, see its build.gradle.kts) while
        // settings pluginManagement holds exclusive repository content. Semantics kept:
        // Google-hosted groups resolve from google() only; everything else is mirror-first.
        google {
            content {
                includeGroupByRegex("androidx\\..*")
                includeGroupByRegex("com\\.android\\..*")
                includeGroupByRegex("com\\.google\\.android\\..*")
            }
        }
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
            content {
                excludeGroupByRegex("androidx\\..*")
                excludeGroupByRegex("com\\.android\\..*")
                excludeGroupByRegex("com\\.google\\.android\\..*")
            }
        }
        gradlePluginPortal {
            content {
                excludeGroupByRegex("androidx\\..*")
                excludeGroupByRegex("com\\.android\\..*")
                excludeGroupByRegex("com\\.google\\.android\\..*")
            }
        }
        google()
        mavenCentral {
            content {
                excludeGroupByRegex("androidx\\..*")
                excludeGroupByRegex("com\\.android\\..*")
                excludeGroupByRegex("com\\.google\\.android\\..*")
            }
        }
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
