plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.hilt)
    alias(libs.plugins.kotlin.ksp)
}

android {
    namespace = "com.browntowndev.enclave.localimagegen"
    compileSdk = 37
    compileSdkMinor = 2
    ndkVersion = providers.gradleProperty("enclave.ndkVersion").get()

    defaultConfig {
        minSdk = 34
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
        externalNativeBuild {
            cmake {
                cppFlags += listOf("-std=c++17", "-fexceptions", "-frtti")
                val cmakeArgs = mutableListOf<String>()
                val localProps = rootProject.file("local.properties")
                if (localProps.exists()) {
                    val qnnSdkDir =
                        localProps
                            .readLines()
                            .firstOrNull { it.startsWith("qnn.sdk.dir=") }
                            ?.substringAfter("=")
                            ?.trim()
                    if (!qnnSdkDir.isNullOrEmpty()) {
                        cmakeArgs += "-DQNN_SDK_ROOT=$qnnSdkDir"
                    }
                }
                if (cmakeArgs.isNotEmpty()) {
                    arguments(*cmakeArgs.toTypedArray())
                }
            }
        }
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildTypes {
        release {
            // MNN is required by default for release builds so a clean
            // checkout without the MNN sources fails instead of shipping
            // the stub CLIP runner (ENC-639). The ephemeral CI gates,
            // which do not provision MNN, opt out explicitly with
            // -Penclave.diffusion.requireMnn=false (ENC-679).
            // The real tokenizer carries the same rule (ENC-946): without
            // tokenizers-cpp the engine has no tokenizer at all, so the
            // ephemeral gates opt out with
            // -Penclave.diffusion.requireTokenizers=false.
            externalNativeBuild {
                cmake {
                    if (providers.gradleProperty("enclave.diffusion.requireMnn").orNull != "false") {
                        arguments("-DENCLAVE_DIFFUSION_REQUIRE_MNN=ON")
                    }
                    if (providers.gradleProperty("enclave.diffusion.requireTokenizers").orNull != "false") {
                        arguments("-DENCLAVE_DIFFUSION_REQUIRE_TOKENIZERS=ON")
                    }
                }
            }
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
                rootProject.file("config/proguard/dont-obfuscate.pro"),
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    implementation(project(":core:domain"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
}