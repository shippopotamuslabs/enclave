plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.browntowndev.enclave.core.infrastructure.data"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        minSdk = 34
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }

    sourceSets {
        getByName("main") {
            // ENC-496: ship the vendored sqlite-vec extension (see
            // src/main/jniLibs/arm64-v8a/README.md). Without it packaged,
            // SQLiteVecInstaller throws at database creation and clean
            // installs crash on launch. :app's verifySqliteVecPackaging
            // task guards the merged output.
            jniLibs.srcDirs("src/main/jniLibs")
        }
        getByName("test") {
            assets.srcDir("$projectDir/schemas")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        debug {
            // ENC-1032: Sean's local daemon override. Empty by default.
            // Pass -PcacDaemonUrlOverride=https://... and
            // -PcacDaemonPasswordOverride=... on a debug build only.
            // Release has no such fields and no Settings surface.
            val daemonUrl = escapeJavaStringLiteral((project.findProperty("cacDaemonUrlOverride") as String?) ?: "")
            val daemonPassword =
                escapeJavaStringLiteral((project.findProperty("cacDaemonPasswordOverride") as String?) ?: "")
            buildConfigField("String", "CAC_DAEMON_URL_OVERRIDE", "\"$daemonUrl\"")
            buildConfigField("String", "CAC_DAEMON_PASSWORD_OVERRIDE", "\"$daemonPassword\"")
        }
    }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

ksp {
    arg("room.generateKotlin", "true")
    arg("room.schemaLocation", "$projectDir/schemas")
}

fun escapeJavaStringLiteral(value: String): String =
    buildString(value.length) {
        value.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

dependencies {
    implementation(project(":core:support:debuglog"))
    implementation(project(":core:support:notifications"))
    implementation(project(":core:infrastructure:toolsearch"))
    implementation(project(":core:domain"))
    implementation(project(":core:application"))
    implementation(project(":core:infrastructure:docgen"))
    implementation(platform(libs.firebase.bom))

    // ONNX Runtime
    implementation(libs.onnxruntime.android)

    // SQLite Android wrapper to bypass load_extension restrictions
    implementation(libs.sqlite.android)

    // AndroidX Core
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.play.services)

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.work)
    ksp(libs.hilt.work.compiler)

    // Room
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // WorkManager
    implementation(libs.work.runtime.ktx)

    // OkHttp
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging.interceptor)

    // DataStore
    implementation(libs.androidx.datastore.preferences)

    // Security — EncryptedSharedPreferences for BYOK API key storage
    implementation(libs.security.crypto)

    // Markdown to HTML conversion
    implementation(libs.commonmark)
    implementation(libs.commonmark.ext.tables)

    // OpenTelemetry API (ENC-313): emitting surface only; the SDK/exporters
    // are initialized by the app module via the official Android agent.
    implementation(platform(libs.opentelemetry.android.bom))
    implementation(libs.opentelemetry.api)

    // Crashlytics (ENC-281): the telemetry router in this module is the
    // single Crashlytics SDK touchpoint; exceptional records live there.
    implementation(libs.firebase.crashlytics)

    // Auth & Credentials
    implementation(libs.firebase.auth)
    implementation(libs.firebase.config)
    implementation(libs.firebase.firestore)
    // ENC-1387: compile-only for Firestore proto Values (snapshot factory);
    // firebase-firestore 27.3.0 supplies protobuf-javalite classes at runtime on device.
    compileOnly(libs.protobuf.javalite)
    implementation(libs.firebase.functions)
    implementation(libs.firebase.storage)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)

    // Test dependencies - JUnit 5 (Jupiter)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.core.ktx)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.room.testing)
    // ENC-460: bundled SQLite driver (JVM variant) so DAO tests run as plain
    // JUnit without Robolectric. The Android variant's libsqliteJni.so is
    // bionic-linked and cannot load on glibc test hosts (and is absent from
    // the unit-test java.library.path), so force standard-jvm selection.
    testImplementation(libs.androidx.sqlite.bundled) {
        attributes {
            attribute(
                org.gradle.api.attributes.java.TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE,
                objects.named(
                    org.gradle.api.attributes.java.TargetJvmEnvironment::class.java,
                    org.gradle.api.attributes.java.TargetJvmEnvironment.STANDARD_JVM,
                ),
            )
        }
    }
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.robolectric.junit.platform)
    testImplementation(libs.kotlin.test.junit5)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlin.reflect)
    testImplementation(libs.turbine)
    testImplementation(libs.androidx.work.testing)
    testImplementation(testFixtures(project(":core:domain")))
    testImplementation(testFixtures(project(":core:application")))
    testImplementation(project(":core:support:testing"))

    // JUnit 5 Engine for test discovery
    testRuntimeOnly("org.junit.platform:junit-platform-engine")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// ENC-456: Gradle test-class detection selects every class in the test
// output, shadows included, and JUnit Jupiter discovery reflects them
// outside the Robolectric sandbox — linking this shadow's hidden-API
// supertype fails (NoClassDefFoundError: android.content.IContentProvider)
// and fails the task even though every real test passes. It is a shadow
// helper, not a test class, so keep it out of discovery entirely.
tasks.withType<Test> {
    filter {
        excludeTestsMatching("com.browntowndev.enclave.core.infrastructure.data.media.FileExtensionMimeTypeShadow")
    }
}
