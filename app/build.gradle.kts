import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.roborazzi)
    alias(libs.plugins.baselineprofile)
}

/**
 * Signing material is loaded only from an injected properties file or environment variables.
 * Nothing secret is ever committed - see docs/PRIVACY.md and .gitignore.
 *
 * Local:  keystore.properties (git-ignored)
 * CI:     SECTSTREAM_STORE_FILE / _STORE_PASSWORD / _KEY_ALIAS / _KEY_PASSWORD from the secret store
 */
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        FileInputStream(keystorePropertiesFile).use { load(it) }
    }
}

fun signingValue(propertyKey: String, envKey: String): String? =
    keystoreProperties.getProperty(propertyKey) ?: System.getenv(envKey)

val releaseStoreFile = signingValue("storeFile", "SECTSTREAM_STORE_FILE")
val releaseStorePassword = signingValue("storePassword", "SECTSTREAM_STORE_PASSWORD")
val releaseKeyAlias = signingValue("keyAlias", "SECTSTREAM_KEY_ALIAS")
val releaseKeyPassword = signingValue("keyPassword", "SECTSTREAM_KEY_PASSWORD")

val hasReleaseSigning = releaseStoreFile != null &&
    releaseStorePassword != null &&
    releaseKeyAlias != null &&
    releaseKeyPassword != null

android {
    namespace = "ir.sectstream"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "ir.sectstream"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "ir.sectstream.testing.SectStreamTestRunner"
        vectorDrawables.useSupportLibrary = true

        // The source base URL is injected, never hard-coded in business logic, so it can be
        // replaced without touching the adapter. See docs/SOURCE_CONTRACT.md.
        buildConfigField("String", "SOURCE_ID", "\"holysect\"")
        buildConfigField("String", "SOURCE_BASE_URL", "\"https://animeandsubholysect.top\"")
        buildConfigField("int", "PARSER_CONTRACT_VERSION", "1")

        // Persian is the default locale; English is fully supported.
        resourceConfigurations += setOf("fa", "en")

        ksp {
            // Exported schemas are committed and every migration is tested.
            arg("room.schemaLocation", "$projectDir/schemas")
            arg("room.incremental", "true")
            arg("room.generateKotlin", "true")
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = true
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            isMinifyEnabled = false
            isPseudoLocalesEnabled = true
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = if (hasReleaseSigning) signingConfigs.getByName("release") else null
            // Release logging is minimal; debug-only trees are stripped by R8 keep rules.
            buildConfigField("boolean", "VERBOSE_LOGGING", "false")
        }
        debug {
            buildConfigField("boolean", "VERBOSE_LOGGING", "true")
        }
    }

    /**
     * Reports signing status explicitly, as the release checklist requires. This runs at
     * configuration time so an unsigned release build can never be mistaken for a signed one.
     */
    gradle.projectsEvaluated {
        if (!hasReleaseSigning) {
            logger.lifecycle(
                "SECTSTREAM RELEASE SIGNING: NOT CONFIGURED - release artifacts will be UNSIGNED. " +
                    "Provide keystore.properties or SECTSTREAM_* environment variables to sign.",
            )
        } else {
            logger.lifecycle("SECTSTREAM RELEASE SIGNING: configured from injected material (SIGNED).")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = false
    }

    kotlin {
        jvmToolchain(libs.versions.javaToolchain.get().toInt())
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "/META-INF/*.kotlin_module",
            )
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = false
            all { test ->
                test.systemProperty("robolectric.graphicsMode", "NATIVE")
                test.systemProperty(
                    "roborazzi.output.dir",
                    "$projectDir/src/test/screenshots",
                )
            }
        }
        animationsDisabled = true
    }

    lint {
        // Rule 15/16: lint must pass with zero errors and no baseline is permitted.
        warningsAsErrors = false
        abortOnError = true
        checkDependencies = true
        checkReleaseBuilds = true
        htmlReport = true
        sarifReport = true
        disable += setOf(
            // Handled deliberately: the app is Persian-first and ships fa + en only.
            "MissingTranslation",
        )
        error += setOf(
            "UnsafeProtectedBroadcastReceiver",
            "ExportedContentProvider",
            "ExportedReceiver",
            "ExportedService",
            "UnsafeIntentLaunch",
            "StringFormatInvalid",
            "Recycle",
        )
    }

    androidResources {
        generateLocaleConfig = true
    }
}

composeCompiler {
    // Stability reports are inspected as part of the performance phase (docs/TESTING.md).
    reportsDestination = layout.buildDirectory.dir("compose_compiler")
    metricsDestination = layout.buildDirectory.dir("compose_compiler")
}

baselineProfile {
    automaticGenerationDuringBuild = false
    saveInSrc = true
}

dependencies {
    // --- compose -------------------------------------------------------------
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.window.size)
    implementation(libs.androidx.compose.material3.adaptive)
    implementation(libs.androidx.compose.material3.adaptive.layout)
    implementation(libs.androidx.compose.material3.adaptive.navigation)
    implementation(libs.androidx.compose.material3.adaptive.suite)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // --- androidx core -------------------------------------------------------
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.splashscreen)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.service)

    // --- navigation 3 --------------------------------------------------------
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)

    // --- paging --------------------------------------------------------------
    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)

    // --- room ----------------------------------------------------------------
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.room.paging)
    ksp(libs.androidx.room.compiler)

    // --- datastore -----------------------------------------------------------
    implementation(libs.androidx.datastore.preferences)

    // --- work ----------------------------------------------------------------
    implementation(libs.androidx.work.runtime.ktx)

    // --- media3 --------------------------------------------------------------
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.ui.compose)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.common)

    // --- di ------------------------------------------------------------------
    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.hilt.work)
    ksp(libs.hilt.compiler)
    ksp(libs.hilt.work.compiler)

    // --- network / parsing ---------------------------------------------------
    implementation(platform(libs.okhttp.bom))
    implementation(libs.okhttp)
    debugImplementation(libs.okhttp.logging)
    implementation(libs.jsoup)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.collections.immutable)

    // --- images --------------------------------------------------------------
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    // --- unit tests ----------------------------------------------------------
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.androidx.paging.testing)
    testImplementation(libs.androidx.work.testing)
    testImplementation(platform(libs.okhttp.bom))
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.coil.test)

    // --- instrumentation tests -----------------------------------------------
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.hilt.android.testing)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.work.testing)
    kspAndroidTest(libs.hilt.compiler)

    baselineProfile(project(":benchmark"))
}
