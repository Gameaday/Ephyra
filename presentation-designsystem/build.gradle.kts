plugins {
    id("ephyra.library")
    id("ephyra.library.compose")
}

android {
    namespace = "ephyra.presentation.designsystem"
}

dependencies {
    // Internal layers the design system is allowed to see: domain models and
    // core.common primitives only. No presentation-core, no data -- this module
    // is the leaf every other presentation module builds on (ADR-0005).
    api(projects.core.common)
    api(projects.core.domain)

    // Compose + theming
    api(compose.foundation)
    api(compose.material3.core)
    api(compose.material.icons)
    api(compose.animation)
    api(compose.ui.tooling.preview)
    api(androidx.lifecycle.runtime.compose)
    api(libs.materialKolor)

    debugImplementation(compose.ui.tooling)

    testImplementation(libs.bundles.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}
