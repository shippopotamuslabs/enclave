plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.androidx.baselineprofile)
    // No kotlin-android plugin: on AGP 9 the built-in Kotlin support compiles
    // src/main/kotlin in com.android.test modules (the same reason :app and
    // the library modules apply only kotlin-compose). Applying
    // org.jetbrains.kotlin.android here is rejected on AGP 9.
}

android {
    namespace = "com.browntowndev.enclave.macrobenchmark"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        minSdk = 34
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // ENC-1115: the app whose Baseline Profile this module generates.
    targetProjectPath = ":app"

    // Lets the benchmark instrumentation run in its own process, separate
    // from the target app process (Macrobenchmark project setup).
    experimentalProperties["android.experimental.self-instrumenting"] = true
}

// No baselineProfile {} block: generation uses the plugin defaults
// (useConnectedDevices = true, no managed devices), i.e. the attached
// physical device. API 33+ devices need no root for profile capture.

dependencies {
    implementation(libs.androidx.benchmark.macro.junit4)
    implementation(libs.androidx.junit)
    implementation(libs.androidx.uiautomator)
    // androidx.test.filters.LargeTest + AndroidJUnitRunner live in
    // monitor/runner; ext:junit does not expose them on the compile
    // classpath under AGP 9 API-scope rules.
    implementation(libs.androidx.test.monitor)
    implementation(libs.androidx.test.runner)
}
