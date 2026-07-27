import io.gitlab.arturbosch.detekt.Detekt

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.baselineprofile) apply false
    alias(libs.plugins.detekt)
    alias(libs.plugins.spotless)
    alias(libs.plugins.roborazzi) apply false
}

allprojects {
    apply(plugin = rootProject.libs.plugins.spotless.get().pluginId)

    extensions.configure<com.diffplug.gradle.spotless.SpotlessExtension> {
        kotlin {
            target("src/**/*.kt")
            targetExclude("**/build/**")
            ktlint(rootProject.libs.versions.ktlint.get())
            trimTrailingWhitespace()
            endWithNewline()
        }
        kotlinGradle {
            target("*.gradle.kts")
            ktlint(rootProject.libs.versions.ktlint.get())
        }
        format("xml") {
            target("src/**/*.xml")
            targetExclude("**/build/**")
            trimTrailingWhitespace()
            endWithNewline()
        }
    }
}

detekt {
    buildUponDefaultConfig = true
    allRules = false
    config.setFrom(files("$rootDir/config/detekt/detekt.yml"))
    // Rule 16: no baseline. Existing findings are fixed, never hidden.
    baseline = null
    parallel = true
    source.setFrom(
        files(
            "app/src/main/java",
            "app/src/test/java",
            "app/src/androidTest/java",
            "benchmark/src/main/java",
        ),
    )
}

tasks.withType<Detekt>().configureEach {
    jvmTarget = libs.versions.javaToolchain.get()
    reports {
        html.required.set(true)
        xml.required.set(true)
        sarif.required.set(true)
        txt.required.set(false)
    }
}

/**
 * Convenience aggregate matching the PR quality gate in docs/TESTING.md.
 * Kept as one entry point so CI and a local developer run exactly the same checks.
 */
tasks.register("qualityGate") {
    group = "verification"
    description = "Format check, Detekt, unit tests and lint - the pull-request gate."
    dependsOn(
        "spotlessCheck",
        "detekt",
        ":app:testDebugUnitTest",
        ":app:lintDebug",
    )
}
