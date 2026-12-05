plugins {
    id("ephyra.library")
}

android {
    namespace = "ephyra.source.bridge"
}

dependencies {
    api(projects.core.domain)
    api(projects.sourceApi)

    testImplementation(libs.bundles.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}
