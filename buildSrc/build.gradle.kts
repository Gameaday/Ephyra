buildscript {
    repositories {
        // Precompiled script plugins (ephyra.android.application.gradle.kts and friends)
        // resolve their plugins {} dependencies from this buildscript classpath, which is
        // governed by neither settings pluginManagement nor the project repositories block:
        // the 2026-12-13 reader-shard CI run died here on a 429 from repo.maven.apache.org
        // while fetching com.android:zipflinger 9.4.1 (an AGP transitive) after the default
        // buildscript repository set (the plugin portal alone) walked plugins.gradle.org ->
        // repo.maven.apache.org. Google first, then the Central mirror, keeps Google-hosted
        // artifacts off the rate-limited path here too; the content filters mirror the
        // settings routing (plain repository lists, since Gradle 9 forbids
        // exclusiveContent in settings pluginManagement alongside a buildscript block).
        google {
            content {
                includeGroupByRegex("androidx\\..*")
                includeGroupByRegex("com\\.android\\..*")
                includeGroupByRegex("com\\.google\\.android\\..*")
            }
        }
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
        mavenCentral {
            content {
                excludeGroupByRegex("androidx\\..*")
                excludeGroupByRegex("com\\.android\\..*")
                excludeGroupByRegex("com\\.google\\.android\\..*")
            }
        }
    }
}

plugins {
    `kotlin-dsl`
}

dependencies {
    implementation(androidx.gradle)
    implementation(kotlinx.gradle)
    implementation(libs.kotlin.compose.gradle)
    implementation(libs.spotless.gradle)
    implementation(gradleApi())
}

repositories {
    // AndroidX/AGP artifacts live only on Google's Maven repository; keep them off
    // rate-limited Maven Central entirely (rationale in settings.gradle.kts).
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
    // Mirror-first with real fallbacks - rationale in settings.gradle.kts.
        maven("https://maven-central.storage-download.googleapis.com/maven2") {
            name = "GoogleMavenCentralMirror"
        }
    gradlePluginPortal()
    mavenCentral()
    google()
}
