import com.android.build.api.artifact.SingleArtifact
import com.android.build.gradle.internal.tasks.MergeNativeLibsTask
import com.google.firebase.crashlytics.buildtools.gradle.CrashlyticsExtension
import org.gradle.api.GradleException
import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.ksp)
    alias(libs.plugins.hilt)
    // ENC-1115: consumer side of Baseline Profile generation. The producer
    // is :macrobenchmark; generation is the manual device task
    // :app:generateBaselineProfile (see the baselineProfile block below).
    alias(libs.plugins.androidx.baselineprofile)
    alias(libs.plugins.google.services) apply false
    alias(libs.plugins.firebase.crashlytics) apply false
    // ENC-889: JUnit 5 for androidTest. The plugin keeps
    // testInstrumentationRunner = AndroidJUnitRunner (below) and, with
    // junit-jupiter on androidTestImplementation, auto-configures the
    // JUnit Platform instrumentation runner. Google ships no first-party
    // JUnit 5 instrumented runner (android/android-test#224).
    alias(libs.plugins.android.junit)
    // ENC-625: standalone screenshot plugin removed; AGP test suite is
    // wired centrally in root build.gradle.kts (ENC-624 programme).
}

// ENC-212: apply the Google Services and Crashlytics plugins only when the
// config file is present. The file is committed in the repo (ENC-224, the
// Stratum STR-204 shape), so normal clones and CI apply both plugins; a
// clone that deletes app/google-services.json builds with Firebase dark.
val hasGoogleServicesJson = file("google-services.json").exists()
if (hasGoogleServicesJson) {
    apply(plugin = "com.google.gms.google-services")
    apply(plugin = "com.google.firebase.crashlytics")
}

// 1. Load properties
val localProperties =
    Properties().apply {
        val localPropertiesFile = rootProject.file("local.properties")
        if (localPropertiesFile.exists()) {
            load(FileInputStream(localPropertiesFile))
        }
    }

ksp {
    // Empty as room is in :core:infrastructure:data
}

android {
    namespace = "com.browntowndev.enclave"
    compileSdk = 37
    compileSdkMinor = 2

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }

    defaultConfig {
        applicationId = "com.browntowndev.enclave"
        minSdk = 34
        targetSdk = 36
        // ENC-248: release.yml passes -PversionCode/-PversionName per
        // release. Defaults (1/"1.0") preserve local-build behavior.
        versionCode = providers.gradleProperty("versionCode").getOrElse("1").toInt()
        versionName = providers.gradleProperty("versionName").getOrElse("1.0")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        buildConfigField("boolean", "ALLOW_CANCEL_DOWNLOAD", "false")
    }

    signingConfigs {
        create("release") {
            // Reference the path relative to the rootProject directory
            storeFile = rootProject.file(".keystore/enclave_keystore.jks")

            // 2. Assign secrets from the properties file
            storePassword = localProperties.getProperty("RELEASE_STORE_PASSWORD")
            keyAlias = localProperties.getProperty("RELEASE_KEY_ALIAS")
            keyPassword = localProperties.getProperty("RELEASE_KEY_PASSWORD")

            // Required for modern AVDs and Play Store compatibility
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        debug {
            // Emulator dev builds: x86_64 system images need x86_64 native
            // libs (sqlite-vec, Rust agent/classifier, ONNX AAR) alongside
            // arm64-v8a. Release stays arm64-only (defaultConfig above).
            ndk {
                abiFilters.clear()
                abiFilters += listOf("arm64-v8a", "x86_64")
            }
        }
        release {
            // ENC-871: enables the plugin's native symbol tasks for this
            // variant (injectCrashlyticsBuildIdsRelease,
            // generateCrashlyticsSymbolFileRelease,
            // uploadCrashlyticsSymbolFileRelease; plugin 3.0.8 source:
            // CrashlyticsPlugin.registerTasks gates all three on this flag,
            // default false, and no task is finalizedBy assembleRelease, so
            // release.yml invokes uploadCrashlyticsSymbolFileRelease
            // explicitly). The extension exists only when the Crashlytics
            // plugin is applied above (google-services.json present, the
            // committed normal case).
            if (hasGoogleServicesJson) {
                // No type-safe `firebaseCrashlytics {}` accessor is generated:
                // the plugin is applied via apply() above, not the plugins
                // block, so configure the build-type extension directly.
                extensions.configure<CrashlyticsExtension> {
                    nativeSymbolUploadEnabled = true
                }
            }
            signingConfig = signingConfigs.getByName("release")
            // ENC-912: R8 shrink + optimize, including unused resources,
            // but never rename (shared config/proguard/dont-obfuscate.pro);
            // res/raw/keep.xml keeps the one string looked up by name.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
                rootProject.file("config/proguard/dont-obfuscate.pro"),
            )
            installation {
                // ENC-1115: stays false, deliberately. AGP's
                // enableBaselineProfile only controls install-time
                // generation during a local `installRelease` ("generate
                // per-SDK level baseline profiles to install with an APK",
                // ApplicationInstallation); on Android 15+ that path fails
                // with INSTALL_BASELINE_PROFILE_FAILED. It does not gate
                // packaging: the committed
                // src/main/generated/baselineProfiles/baseline-prof.txt is
                // compiled into assets/dexopt/baseline.prof in every
                // sideloaded APK regardless, which is how the profile ships
                // without Google Play delivery.
                enableBaselineProfile = false
            }
        }
        // Unit-test coverage is owned by the root build (ENC-402): off unless
        // -Pcoverage is set or a jacoco report task is requested.
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "META-INF/DEPENDENCIES"
            excludes += "META-INF/INDEX.LIST"
            excludes += "mozilla/public-suffix-list.txt"
            excludes += "META-INF/AL2.0"
            excludes += "META-INF/LGPL2.1"
            // jakarta.annotation-api + jakarta.inject-api (new transitives) both ship NOTICE.md
            excludes += "META-INF/NOTICE.md"
        }
    }
}

// ENC-1115: Enclave has a single flavor-less release variant and ships by
// sideload, so merge every generated profile into the one main-source-set
// file (app/src/main/generated/baselineProfiles/baseline-prof.txt, plus
// startup-prof.txt for the includeInStartupProfile rules). That file is
// what AGP compiles into the APK; the Gradle task is therefore the merged
// :app:generateBaselineProfile, not a per-variant generateRelease* task.
// saveInSrc stays at its default (true) so generation writes back into
// src/. automaticGenerationDuringBuild stays false (the default): release
// CI builds the sideload APK with no attached device, so generation is a
// manual on-device step and the generated file is committed.
baselineProfile {
    mergeIntoMain = true
    automaticGenerationDuringBuild = false
}

tasks.withType<Test> {
    // Screenshot plugin generates JUnit4 tests; the root build keeps those
    // tasks on useJUnit().
    if (!name.contains("ScreenshotTest")) {
        useJUnitPlatform()
    }
}

// Disable connectedAndroidTest for unit test coverage
tasks.matching { it.name.startsWith("connected") && it.name.endsWith("AndroidTest") }.configureEach {
    enabled = false
}

dependencies {
    implementation(project(":core:support:debuglog"))
    // llama-android / local-image-gen-android native libraries are
    // depended on only by :core:infrastructure:inference; their .so
    // files reach the APK transitively through that module.
    // whisper-android is an external library (own repo), substituted by the
    // composite build in settings.gradle.kts during development (ENC-53).
    implementation(libs.whisper.android)
    implementation(project(":core:domain"))
    implementation(project(":core:application"))
    implementation(project(":core:crash-boundary"))
    implementation(project(":core:infrastructure:data"))
    implementation(project(":core:infrastructure:agent"))
    implementation(project(":core:presentation:ui"))
    implementation(project(":feature:onboarding"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:history"))
    implementation(project(":feature:download"))
    implementation(project(":feature:chat"))
    implementation(project(":feature:moa-pipeline-worker"))
    implementation(project(":feature:chat-inference-service"))
    implementation(project(":core:infrastructure:inference"))
    implementation(project(":feature:studio"))
    implementation(project(":feature:studio-generation-service"))
    // ENC-1115: applies the in-APK baseline profile on device (and is what
    // Macrobenchmark needs to capture/reset profiles on the target).
    implementation(libs.androidx.profileinstaller)
    // ENC-1115: Baseline Profile producer; consumed only by the
    // generateBaselineProfile task, never packaged into the APK.
    baselineProfile(project(":macrobenchmark"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.litertlm.android)
    implementation(platform(libs.firebase.bom))
    implementation(platform(libs.grpc.bom))
    implementation(libs.firebase.crashlytics)
    // ENC-871: native (NDK) crash capture — ONNX/llama/LiteRT/image-gen/Rust
    // segfaults never reach Java Crashlytics without the NDK handler library.
    // Collection stays gated by the same opt-in as Java fatals: CrashBoundaryImpl
    // calls setCrashlyticsCollectionEnabled on the shared FirebaseCrashlytics
    // instance, which governs local persistence and upload of native reports too;
    // this dependency adds no other SDK touchpoint.
    implementation(libs.firebase.crashlytics.ndk)
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.functions)
    implementation(libs.grpc.android)
    implementation(libs.grpc.okhttp)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.hilt.android)
    implementation(libs.androidx.compose.ui.text)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.foundation)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.hilt.work)
    implementation(libs.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.work.runtime.ktx)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging.interceptor)
    // Official OpenTelemetry Android SDK + agent (ENC-313): initializes the
    // SDK in EnclaveApplication and exports logs/metrics over OTLP/HTTP to
    // the otelProxy function (ENC-482) with a dynamic Firebase ID-token header.
    implementation(platform(libs.opentelemetry.android.bom))
    implementation(libs.opentelemetry.android.agent)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.media3.datasource)
    testImplementation(project(":core:infrastructure:data"))
    testImplementation(project(":core:support:testing"))
    testImplementation(testFixtures(project(":core:domain")))
    testImplementation(testFixtures(project(":core:application")))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test.junit5)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.robolectric)
    testImplementation(libs.robolectric.junit.platform)
    testImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.hilt.android.testing)
    // ENC-889: Jupiter API/engine for androidTest; presence on this
    // configuration is what makes the mannodermaus plugin (above)
    // configure JUnit 5 instrumentation tests. testFixtures(ui) supplies
    // the shared ComposeRuleExtension bridge used by MainScreenErrorTest.
    androidTestImplementation(libs.junit.jupiter)
    androidTestImplementation(testFixtures(project(":core:presentation:ui")))
    kspAndroidTest(libs.hilt.compiler)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // Coil 3 for Image Loading and Custom Decryption
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
}

// =============================================================================
// Dependency Resolution Strategy
// =============================================================================
configurations.all {
    resolutionStrategy.eachDependency {
        if (requested.group == "io.grpc") {
            useVersion(libs.versions.grpc.get())
        }
        if (requested.group == "net.java.dev.jna" && requested.name == "jna") {
            useVersion(libs.versions.jna.get())
        }
    }
}

// =============================================================================
// llama-android native library
// =============================================================================
// The llama JNI library is the single CMake NEON build (ENC-629); there is
// no checked-in prebuilt variant. ./build-kleidiai.sh only refreshes
// libc++_shared.so in llama-android jniLibs from the pinned NDK.

// =============================================================================
// sqlite-vec Packaging Check (ENC-496)
// ==============================================================================
// SQLiteVecInstaller throws at database creation when libsqlite_vec.so is
// absent from the installed APK, so a missing vendored library (core/data
// jniLibs) is a launch crash on every clean install. Fail the build when
// any app variant's merged native libs lack it.
//
// Only variants in the current build model are checked (ENC-601): output
// dirs for removed variants linger under merged_native_libs/ indefinitely
// (Gradle never prunes them), and scanning every directory on disk
// false-failed local builds on those stale outputs.
//
// ENC-644: presence is not enough. Android 15+ devices with 16 KB pages
// require every PT_LOAD segment to be aligned to at least 0x4000
// (16384); the upstream 4 KB-aligned build fails to load there. The
// per-variant check therefore also parses the merged ELF's program
// headers and fails below that alignment.

val verifySqliteVecPackaging =
    tasks.register("verifySqliteVecPackaging") {
        group = "verification"
        description =
            "Ensures libsqlite_vec.so (vendored sqlite-vec, ENC-496) is merged into every app variant."
    }

androidComponents {
    onVariants(selector().all()) { variant ->
        val variantName = variant.name
        val capitalized = variantName.replaceFirstChar { it.uppercase() }
        // Query the merged-native-libs artifact here, in the onVariants
        // callback: AGP only allows artifacts.get() before the variant is
        // finalized, not inside the lazily realized task registration
        // (ENC-696).
        val mergedNativeLibsDir = variant.artifacts.get(SingleArtifact.MERGED_NATIVE_LIBS)
        val verifyVariant =
            tasks.register("verifySqliteVecPackaging$capitalized") {
                group = "verification"
                description =
                    "Ensures libsqlite_vec.so is merged into the $variantName variant (ENC-496)."

                // Declaring the artifact as an input wires the implicit
                // dependency on the merge task and keeps the provider out
                // of the doLast closure (configuration-cache safe).
                inputs.dir(mergedNativeLibsDir)

                doLast {
                    // Little-endian ELF field readers (ENC-697): the
                    // header and program-header decodes below are
                    // one-line reads through these instead of repeated
                    // byte-loop scaffolding. They are local to the task
                    // action on purpose: a configuration-cache-restored
                    // action cannot call script-level functions.
                    fun u16le(bytes: ByteArray, offset: Int): Int =
                        (bytes[offset].toInt() and 0xFF) or
                            ((bytes[offset + 1].toInt() and 0xFF) shl 8)

                    val EM_AARCH64 = 183
                    val EM_X86_64 = 62

                    fun u32le(bytes: ByteArray, offset: Int): Long {
                        var value = 0L
                        for (i in 0 until 4) {
                            value = value or ((bytes[offset + i].toLong() and 0xFF) shl (8 * i))
                        }
                        return value
                    }

                    fun u64le(bytes: ByteArray, offset: Int): Long {
                        var value = 0L
                        for (i in 0 until 8) {
                            value = value or ((bytes[offset + i].toLong() and 0xFF) shl (8 * i))
                        }
                        return value
                    }

                    // The declared input is the merged directory; Gradle
                    // flattens a directory input to the files under it,
                    // which is exactly the set this check walks.
                    val mergedFiles = inputs.files.files
                    if (mergedFiles.isEmpty()) {
                        throw GradleException(
                            "sqlite-vec packaging check found no merged native libs for " +
                                "variant $variantName (the merged-native-libs input is empty)",
                        )
                    }
                    val packagedFiles =
                        mergedFiles
                            .filter { it.isFile && it.name == "libsqlite_vec.so" }
                            .toList()
                    if (packagedFiles.isEmpty()) {
                        throw GradleException(
                            "App packaging is missing libsqlite_vec.so in variants: [$variantName]. " +
                                "It is vendored at core/infrastructure/data/src/main/jniLibs/arm64-v8a/libsqlite_vec.so " +
                                "(ENC-496, plus an x86_64 build beside it for emulator debug builds) " +
                                "and must be tracked in git (see the .gitignore allowlist).",
                        )
                    }
                    var sawAarch64 = false
                    var sawX8664 = false
                    for (packagedFile in packagedFiles) {
                        val elf = packagedFile.readBytes()
                        // Every packaging failure names the same file the
                        // same way (ENC-697); fail() keeps that prefix in
                        // one place.
                        val fail: (String) -> Nothing = { detail ->
                            throw GradleException(
                                "libsqlite_vec.so in variant $variantName at $packagedFile $detail",
                            )
                        }
                        val elfMagicOk =
                            elf.size >= 64 &&
                                elf[0] == 0x7f.toByte() &&
                                elf[1] == 'E'.code.toByte() &&
                                elf[2] == 'L'.code.toByte() &&
                                elf[3] == 'F'.code.toByte()
                        if (!elfMagicOk) {
                            fail("is not a valid ELF file (bad magic or truncated header, ENC-644).")
                        }
                        val eiClass = elf[4].toInt() and 0xFF
                        if (eiClass != 2) {
                            fail("is not ELF64 (EI_CLASS=$eiClass, expected 2, ENC-644).")
                        }
                        val eiData = elf[5].toInt() and 0xFF
                        if (eiData != 1) {
                            fail("is not little-endian (EI_DATA=$eiData, expected 1, ENC-644).")
                        }
                        val eType = u16le(elf, 16)
                        if (eType != 3) {
                            fail("is not a shared library (e_type=$eType, expected ET_DYN=3, ENC-644).")
                        }
                        val eMachine = u16le(elf, 18)
                        if (eMachine != EM_AARCH64 && eMachine != EM_X86_64) {
                            fail(
                                "is not AArch64 or x86_64 " +
                                    "(e_machine=$eMachine, expected EM_AARCH64=$EM_AARCH64 or EM_X86_64=$EM_X86_64, ENC-644).",
                            )
                        }
                        if (eMachine == EM_AARCH64) {
                            sawAarch64 = true
                        } else if (eMachine == EM_X86_64) {
                            sawX8664 = true
                        }
                        val phoff = u64le(elf, 32)
                        val phentsize = u16le(elf, 54)
                        val phnum = u16le(elf, 56)
                        if (phnum == 0xFFFF) {
                            fail(
                                "uses the extended program-header count (PN_XNUM, ENC-644); " +
                                    "this packaging check does not support it.",
                            )
                        }
                        if (phentsize < 56) {
                            fail("has invalid e_phentsize=$phentsize (Elf64_Phdr is 56 bytes, ENC-644).")
                        }
                        var loadSegmentCount = 0
                        for (index in 0 until phnum) {
                            val headerOffset = phoff + index.toLong() * phentsize
                            if (headerOffset < 0 || headerOffset > elf.size - 56L) {
                                fail("has a truncated program header at offset $headerOffset (ENC-644).")
                            }
                            val headerStart = headerOffset.toInt()
                            val segmentType = u32le(elf, headerStart)
                            if (segmentType == 1L) {
                                loadSegmentCount++
                                val alignment = u64le(elf, headerStart + 48)
                                if (alignment < 0x4000L) {
                                    fail(
                                        "has PT_LOAD segment $index with p_align=0x${alignment.toString(16)} " +
                                            "($alignment), below the 0x4000 (16384) minimum required for " +
                                            "16 KB page devices (ENC-644). Rebuild it with " +
                                            "-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384.",
                                    )
                                }
                            }
                        }
                        if (loadSegmentCount == 0) {
                            fail("has no PT_LOAD segments (ENC-644).")
                        }
                    }
                    // The arm64 guarantee stands: every variant must still
                    // ship an AArch64 libsqlite_vec.so. x86_64 is additive
                    // (emulator debug builds only), never a substitute.
                    if (!sawAarch64) {
                        throw GradleException(
                            "libsqlite_vec.so in variant $variantName has no AArch64 " +
                                "(EM_AARCH64=$EM_AARCH64) file; every variant must ship the arm64-v8a build (ENC-644).",
                        )
                    }
                    // Debug builds target x86_64 emulators, so the debug
                    // variant must also ship the x86_64 build. Release stays
                    // arm64-only and is not required to carry it.
                    if (variantName == "debug" && !sawX8664) {
                        throw GradleException(
                            "libsqlite_vec.so in variant $variantName has no x86_64 " +
                                "(EM_X86_64=$EM_X86_64) file; debug builds must ship the build vendored at " +
                                "core/infrastructure/data/src/main/jniLibs/x86_64/libsqlite_vec.so (ENC-644).",
                        )
                    }
                    logger.lifecycle(
                        "Verified libsqlite_vec.so packaging in variant: $variantName",
                    )
                }
            }

        verifySqliteVecPackaging.configure { dependsOn(verifyVariant) }
    }
}

// Finalize each variant's merge task with that variant's packaging
// check, so the check sees the variant's completed output and never
// stale dirs (ENC-601). Registered once (ENC-700): the verify task
// name derives from the merge task name (merge<Variant>NativeLibs
// -> verifySqliteVecPackaging<Variant>); the names guard keeps the
// old no-op behavior for any merge task whose variant registered no
// verify task.
tasks.withType<MergeNativeLibsTask>().configureEach {
    val verifyTaskName =
        "verifySqliteVecPackaging" +
            name.removePrefix("merge").removeSuffix("NativeLibs")
    if (tasks.names.contains(verifyTaskName)) {
        finalizedBy(tasks.named(verifyTaskName))
    }
}
