plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.browntowndev.enclave.core.telemetrygate"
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
    // api: the gate's public signatures expose domain telemetry models
    // (OperationOutcome, InferenceOutcome, ToolOutcome, ProviderMetric).
    api(project(":core:domain"))
    // api: EmitOperationOutcomeUseCase carries a public @Inject constructor
    // (same choice as :core:infrastructure:logging).
    api(libs.javax.inject)

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlinx.coroutines.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}
