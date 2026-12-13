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
        // AndroidX/AGP artifacts are published ONLY to Google's Maven repository, never
        // to Maven Central. Content filters keep them on google() alone so they never
        // touch a rate-limited repository: on 2026-12-09 a 429 from repo.maven.apache.org
        // failed :source-api's resolution of androidx.activity:activity:1.7.0 - an
        // artifact Central does not even host - because the Central mirror cannot serve
        // it and mavenCentral() sat before google() in the lookup order.
        // Content filters rather than exclusiveContent: Gradle 9 forbids declaring
        // buildscript.repositories (buildSrc needs one, see its build.gradle.kts) while
        // settings pluginManagement holds exclusive repository content. dependency-
        // ResolutionManagement keeps its exclusiveContent, which has no such conflict.
        google {
            content {
                includeGroupByRegex("androidx\\..*")
                includeGroupByRegex("com\\.android\\..*")
                includeGroupByRegex("com\\.google\\.android\\..*")
            }
        }
        // Mirror-first: see dependencyResolutionManagement below.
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
        // AndroidX/AGP artifacts are published ONLY to Google's Maven repository, never
        // to Maven Central. Route them exclusively to google() so they never touch
        // Central at all: on 2026-12-09 a 429 from repo.maven.apache.org failed
        // :source-api's resolution of androidx.activity:activity:1.7.0 - an artifact
        // Central does not even host - because the Central mirror cannot serve it and
        // mavenCentral() sat before google() in the lookup order.
        exclusiveContent {
            forRepository {
                google()
            }
            filter {
                includeGroupByRegex("androidx\\..*")
                includeGroupByRegex("com\\.android\\..*")
                includeGroupByRegex("com\\.google\\.android\\..*")
            }
        }
        // Mirror-first resolution: Google's mirror of Maven Central is tried BEFORE the
        // real repositories, so Maven Central's rate limiting of GitHub Actions' shared
        // runner IPs (HTTP 429) is out of the failure path; the real repositories remain
        // as fallbacks for anything the mirror misses (freshly published artifacts can
        // lag the mirror briefly). History: 2026-11-30 lost the Robolectric
        // nativeruntime-dist-compat jar to a 429 twice (then fixed with an
        // org.robolectric-only exclusive route, subsumed by this change), and the
        // 2026-12-09 nightly died in :buildSrc buildscript resolution on Kotlin 2.4.21
        // POMs, a path project-level routing never covered.
        maven("https://maven-central.storage-download.googleapis.com/maven2") {
            name = "GoogleMavenCentralMirror"
        }
        google()
        maven(url = "https://www.jitpack.io")
        mavenCentral()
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
