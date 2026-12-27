plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.browntowndev.enclave.core.application"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        minSdk = 34
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    testFixtures {
        enable = true
    }

    packaging {
        resources {
            excludes += "META-INF/LICENSE.md"
            excludes += "META-INF/LICENSE*"
            excludes += "META-INF/NOTICE*"
        }
    }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

dependencies {
    implementation(project(":core:domain"))
    // api: TelemetryEventPort and EmitOperationOutcomeUseCase moved to the
    // gate module (ENC-1173 slice 1) but were part of this module's public
    // API; re-export so consumers naming them compile unchanged.
    api(project(":core:telemetry-gate"))
    testImplementation(project(":core:infrastructure:logging"))
    implementation("org.jetbrains.kotlin:kotlin-stdlib")
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.javax.inject)

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test.junit5)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.kotlin.reflect)
    testImplementation(libs.turbine)
    testImplementation(project(":core:support:testing"))
    testImplementation(testFixtures(project(":core:domain")))

    testFixturesApi(libs.junit.jupiter)
    testFixturesImplementation("org.jetbrains.kotlin:kotlin-stdlib")
    testFixturesImplementation(libs.kotlinx.coroutines.core)
    testFixturesImplementation(project(":core:domain"))
}
