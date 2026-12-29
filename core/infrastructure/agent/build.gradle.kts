plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.browntowndev.enclave.core.agent"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        minSdk = 34
    }

    sourceSets {
        getByName("main") {
            jniLibs.srcDirs("src/main/jniLibs")
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

dependencies {
    implementation(project(":core:support:debuglog"))
    implementation(project(":core:domain"))
    implementation(project(":core:application"))
    implementation(libs.uniffi.kotlin.runtime) {
        exclude(group = "net.java.dev.jna", module = "jna")
    }
    implementation(libs.jna.android) {
        artifact { type = "aar" }
    }
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test.junit5)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(project(":core:support:testing"))
    testImplementation(testFixtures(project(":core:domain")))
    testImplementation(testFixtures(project(":core:application")))
    testImplementation(libs.turbine)
    testImplementation(libs.mockk)
    testRuntimeOnly("net.java.dev.jna:jna:${libs.versions.jna.get()}")
}
