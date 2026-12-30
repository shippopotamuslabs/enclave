plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.ksp)
    alias(libs.plugins.hilt)
    // ENC-627: standalone screenshot plugin removed; AGP test suite is
    // wired centrally in root build.gradle.kts (ENC-624 programme).
}

val notificationsIconDep = dependencies.create(project(":core:support:notifications"))

android {
    namespace = "com.browntowndev.enclave.core.ui"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        minSdk = 34
        buildConfigField("boolean", "ALLOW_CANCEL_DOWNLOAD", "false")
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
        // ENC-1343: the notification-icon screenshot test renders the
        // canonical asset from :core:support:notifications. The suite
        // itself is created centrally in root build.gradle.kts
        // (ENC-624), so configure it lazily here (test-only edge).
        screenshotTests.configureEach {
            dependencies {
                implementation(notificationsIconDep)
            }
        }
    }

    testFixtures {
        enable = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(project(":core:crash-boundary"))
    implementation(project(":core:support:debuglog"))
    implementation(project(":core:domain"))
    implementation(project(":core:application"))

    // AndroidX Core
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.browser)

    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui.text)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.telephoto.zoomable.image.coil3)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.haze)
    implementation(libs.haze.blur)

    // Lifecycle
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    // Markdown rendering
    implementation(libs.mikepenz.markdown.renderer)
    implementation(libs.mikepenz.markdown.renderer.m3)
    implementation(libs.mikepenz.markdown.renderer.code)
    implementation(libs.jlatexmath.android)

    // Media3
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)

    // Testing
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.robolectric)
    testImplementation(libs.robolectric.junit.platform)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(project(":core:support:testing"))
    testRuntimeOnly(libs.junit.platform.launcher)
    testRuntimeOnly(libs.junit.vintage.engine)

    // TestFixtures (ENC-444): shared staged-sheet harness for screenshot
    // tests in this module and downstream feature modules.
    testFixturesImplementation(platform(libs.androidx.compose.bom))
    testFixturesImplementation(libs.androidx.compose.ui)
    testFixturesImplementation(libs.androidx.compose.material3)
    testFixturesImplementation(libs.androidx.compose.foundation)
    testFixturesImplementation(libs.haze)
    // ComposeRuleExtension bridge (ENC-903) lives in testFixtures so feature
    // Robolectric Compose tests can register it under JUnit 5.
    testFixturesImplementation(libs.androidx.compose.ui.test.junit4)
    testFixturesImplementation(libs.junit.jupiter)
    testFixturesImplementation(libs.coil.compose)
}

tasks.withType<Test> {
    useJUnitPlatform()
}
