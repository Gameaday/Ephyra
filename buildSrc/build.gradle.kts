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
