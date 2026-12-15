plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.browntowndev.enclave.llama"
    compileSdk = 37
    compileSdkMinor = 2
    ndkVersion = providers.gradleProperty("enclave.ndkVersion").get()

    defaultConfig {
        minSdk = 34
        // ENC-912: JniLlamaEngine keeps ship to the consuming app's R8 run.
        consumerProguardFiles("consumer-rules.pro")

        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        externalNativeBuild {
            cmake {
                cppFlags("-std=c++17")

                arguments("-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    val hasLlamaCpp = file("../third_party/llama.cpp/CMakeLists.txt").exists()
    if (hasLlamaCpp) {
        externalNativeBuild {
            cmake {
                path = file("src/main/cpp/CMakeLists.txt")
                version = "3.22.1"
            }
        }
    } else {
        println("Skipping externalNativeBuild: third_party/llama.cpp not found. (Expected in CI environments)")
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.kotlin.test.junit5)
}

// ENC-643: JniLlamaEngine's private external fun native* methods bind by name
// to Java_<package>_<Class>_<method> exports in llama-jni.cpp. The class moved
// from feature/inference to core/infrastructure/inference (ENC-276) while the
// exports kept the stale prefix, so every call threw UnsatisfiedLinkError.
// This check text-parses both sides and fails the build on any mismatch
// (including a resurrected stale feature_inference prefix), instead of
// letting the failure surface only on device.
val verifyJniSymbols = tasks.register("verifyJniSymbols") {
    description = "Verify llama-jni.cpp Java_ exports match JniLlamaEngine external fun declarations."
    group = "verification"

    val kotlinFile =
        rootDir.resolve(
            "core/infrastructure/inference/src/main/kotlin/com/browntowndev/enclave/" +
                "core/infrastructure/inference/llama/JniLlamaEngine.kt",
        )
    val cppFile = project.file("src/main/cpp/llama-jni.cpp")
    inputs.files(kotlinFile, cppFile)
    // No outputs declared on purpose: this check must run on every build.

    doLast {
        check(kotlinFile.isFile) { "JniLlamaEngine.kt not found at $kotlinFile" }
        check(cppFile.isFile) { "llama-jni.cpp not found at $cppFile" }

        val kotlinText = kotlinFile.readText()
        val cppText = cppFile.readText()

        val packageName =
            Regex("""^package\s+([\w.]+)""", RegexOption.MULTILINE)
                .find(kotlinText)
                ?.groupValues
                ?.get(1)
                ?: throw GradleException("[verifyJniSymbols] No package declaration in $kotlinFile")
        val className = kotlinFile.nameWithoutExtension
        val externalNames =
            Regex("""external\s+fun\s+(\w+)""")
                .findAll(kotlinText)
                .map { it.groupValues[1] }
                .toSet()
        check(externalNames.isNotEmpty()) { "[verifyJniSymbols] No external fun declarations in $kotlinFile" }

        val prefix = "Java_" + packageName.replace('.', '_') + "_" + className + "_"
        val expected = externalNames.map { prefix + it }.toSet()
        val exported =
            Regex("""Java_([A-Za-z0-9_]+)\s*\(""")
                .findAll(cppText)
                .map { "Java_" + it.groupValues[1] }
                .toSet()
        // Only this class's exports are in scope; stale names still contain
        // "_<Class>_" so they surface below as unexpected exports.
        val classExports = exported.filter { it.contains("_" + className + "_") }.toSet()

        val staleTokens = listOf("feature_inference_llama", "feature/inference/llama")
        val staleHits = staleTokens.filter { cppText.contains(it) }
        val missing = expected - exported
        val extra = classExports - expected

        if (missing.isNotEmpty() || extra.isNotEmpty() || staleHits.isNotEmpty()) {
            throw GradleException(
                buildString {
                    appendLine("[verifyJniSymbols] JNI symbol mismatch between $kotlinFile and $cppFile (ENC-643):")
                    missing.forEach { appendLine("  missing export for Kotlin external: $it") }
                    extra.forEach { appendLine("  unexpected export in llama-jni.cpp: $it") }
                    staleHits.forEach { appendLine("  stale pre-ENC-276 token still present in llama-jni.cpp: $it") }
                    append("  expected prefix: $prefix (from package $packageName)")
                },
            )
        }
        logger.lifecycle("[verifyJniSymbols] OK: ${expected.size} exports match $className external declarations.")
    }
}

tasks
    .matching { it.name == "preBuild" || it.name == "assembleDebug" }
    .configureEach { dependsOn(verifyJniSymbols) }