plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.browntowndev.enclave.core.testing"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        minSdk = 34
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    testOptions {
        unitTests.all {
            it.useJUnitPlatform()
        }
    }

    packaging {
        resources {
            excludes += "META-INF/LICENSE.md"
            excludes += "META-INF/LICENSE-notice.md"
            excludes += "META-INF/LICENSE*"
            excludes += "META-INF/NOTICE*"
        }
    }
}

dependencies {
    api(project(":core:infrastructure:logging"))
    implementation(project(":core:infrastructure:toolsearch"))
    implementation(project(":core:domain"))
    implementation(project(":core:application"))
    implementation(project(":core:presentation:ui"))
    implementation(libs.kotlinx.serialization.json)
    api(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    api(libs.kotlinx.coroutines.test)
}
