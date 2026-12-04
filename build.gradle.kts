// Top-level build file. Per-module configuration lives in each module's build.gradle.kts.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.kover) apply false
}

// Coverage (AUD-596): Kover is applied to every module so each one gets
// koverHtmlReportDebug / koverXmlReportDebug. No per-module config is
// needed beyond this; reports are generated from the unit-test runs.
subprojects {
    apply(plugin = "org.jetbrains.kotlinx.kover")
}
