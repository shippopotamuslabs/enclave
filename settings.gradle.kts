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
        // ENC-838: com.github.requery:sqlite-android is JitPack-only
        // (Central and Google's mirror 404 it). A Central 429 on that
        // probe is fatal and aborts resolution before JitPack is
        // reached, so exclude the group everywhere except JitPack.
        google {
            content {
                excludeGroup("com.github.requery")
            }
        }
        // ENC-404: Maven Central mirror first (see pluginManagement above).
        maven {
            name = "MavenCentralMirror"
            url = uri("https://maven-central.storage-download.googleapis.com/maven2")
            content {
                excludeGroup("com.github.requery")
            }
        }
        mavenCentral {
            content {
                excludeGroup("com.github.requery")
            }
        }
        maven {
            name = "JitPack"
            url = uri("https://jitpack.io")
            content {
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
include(":core:application")
include(":core:infrastructure:data")
include(":core:infrastructure:inference")
include(":core:infrastructure:agent")
include(":core:infrastructure:docgen")
include(":core:infrastructure:logging")
include(":core:presentation:ui")
include(":core:support:testing")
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
