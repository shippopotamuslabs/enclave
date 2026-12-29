pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        // ENC-404: Google's mirror of Maven Central, consulted before
        // Central itself. repo.maven.apache.org rate-limits the shared
        // egress IPs of hosted CI runners (HTTP 429 bursts that kill jobs
        // during dependency resolution); the mirror serves identical
        // content without that throttle, and Central stays as fallback.
        maven {
            name = "MavenCentralMirror"
            url = uri("https://maven-central.storage-download.googleapis.com/maven2")
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // ENC-404: Maven Central mirror first (see pluginManagement above).
        maven {
            name = "MavenCentralMirror"
            url = uri("https://maven-central.storage-download.googleapis.com/maven2")
        }
        mavenCentral()
        // ENC-838: com.github.requery is JitPack-only (Central and the mirror 404 it,
        // and a Central 429 is fatal before JitPack is reached), so exclusiveContent
        // routes the group to JitPack only and excludes it from every other repository.
        exclusiveContent {
            forRepository {
                maven {
                    name = "JitPack"
                    url = uri("https://jitpack.io")
                }
            }
            filter {
                includeGroup("com.github.requery")
            }
        }
        maven { url = uri("https://maven.mozilla.org/maven2/") }
    }
}

rootProject.name = "Enclave"
include(":app")
include(":llama-android")
include(":local-image-gen-android")

// Core modules, grouped by layer role (directory = Gradle path).
// Domain/application are the true layers; everything under
// infrastructure/ implements application ports and is wired in :app.
include(":core:domain")
include(":core:crash-boundary")
include(":core:telemetry-gate")
include(":core:application")
include(":core:infrastructure:data")
include(":core:infrastructure:inference")
include(":core:infrastructure:agent")
include(":core:infrastructure:docgen")
include(":core:infrastructure:logging")
include(":core:infrastructure:toolsearch")
include(":core:presentation:ui")
include(":core:support:testing")
include(":core:support:notifications")
include(":core:support:debuglog")
include(":detekt-rules")

// Feature modules
include(":feature:chat")
include(":feature:download")
include(":feature:history")
include(":feature:settings")
include(":feature:moa-pipeline-worker")
include(":feature:chat-inference-service")
include(":feature:studio")
include(":feature:studio-generation-service")
include(":feature:onboarding")

// ENC-1115: Baseline Profile producer (com.android.test). Drives :app on a
// connected device to generate the in-APK profile; never shipped itself.
include(":macrobenchmark")

// whisper-android lives in its own repo (browntown.development-group/whisper-android),
// vendored as a submodule and consumed via composite build (ENC-53). The Maven
// coordinates are substituted with the included build's projects during development.
includeBuild("third_party/whisper-android") {
    dependencySubstitution {
        substitute(module("com.shippopotamuslabs:whisper-android"))
            .using(project(":whisper-android"))
        substitute(module("com.shippopotamuslabs:whisper-android-hilt"))
            .using(project(":whisper-android-hilt"))
    }
}
