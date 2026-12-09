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
    // Mirror-first with real fallbacks - rationale in settings.gradle.kts.
        maven("https://maven-central.storage-download.googleapis.com/maven2") {
            name = "GoogleMavenCentralMirror"
        }
    gradlePluginPortal()
    mavenCentral()
    google()
}
