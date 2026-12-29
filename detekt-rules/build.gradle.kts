plugins {
    id("org.jetbrains.kotlin.jvm")
}

group = "com.browntowndev.enclave"
version = "1.0.0"

val architectureTest = sourceSets.create("architectureTest") {
    kotlin.srcDir("src/architectureTest/kotlin")
}

// ENC-1173: architecture tests read the single-source application-class
// module list from main (EnclavePathFilters.APPLICATION_CLASS_MODULE_DIRS).
// Associate the architectureTest compilation with main as a friend so it
// can see main's internal declarations (as the test compilation already
// does by default), instead of widening visibility or hand-building
// classpaths.
val kotlinJvm = the<org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension>()
kotlinJvm.target.compilations
    .getByName("architectureTest")
    .associateWith(kotlinJvm.target.compilations.getByName("main"))

val architectureTestImplementation: Configuration = configurations.getByName("architectureTestImplementation")
val architectureTestRuntimeOnly: Configuration = configurations.getByName("architectureTestRuntimeOnly")

dependencies {
    compileOnly(libs.detekt.api)
    testImplementation(libs.detekt.api)
    testImplementation(libs.detekt.parser)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)

    architectureTestImplementation(libs.konsist)
    architectureTestImplementation(libs.junit.jupiter)
    architectureTestRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<Test> {
    useJUnitPlatform()
}

tasks.register<Test>("architectureTest") {
    description = "Runs cross-module Konsist real-AST architecture checks (presentation + core)."
    group = JavaBasePlugin.VERIFICATION_GROUP
    testClassesDirs = architectureTest.output.classesDirs
    classpath = architectureTest.runtimeClasspath
    useJUnitPlatform()
    // Konsist scopes over all production sources are heap-heavy and retained
    // per test class; a shared worker OOMs in CI (ENC-904). One fork, fresh
    // JVM per class, explicit heap independent of the root test defaults.
    maxHeapSize = "3g"
    maxParallelForks = 1
    forkEvery = 1
    systemProperty("enclave.repoRoot", rootProject.projectDir.absolutePath)
    inputs.files(
        rootProject.fileTree(rootProject.projectDir) {
            // Mirror the ArchitectureTestSupport production walk exactly:
            // app + every core child/grandchild + every feature module,
            // under both src/main/kotlin and src/main/java layouts, so any
            // directory the loader scans also invalidates this task.
            include(
                "app/src/main/**/*.kt",
                "app/src/main/**/*.java",
                "core/*/src/main/**/*.kt",
                "core/*/src/main/**/*.java",
                "core/*/*/src/main/**/*.kt",
                "core/*/*/src/main/**/*.java",
                "feature/*/src/main/**/*.kt",
                "feature/*/src/main/**/*.java",
                // ENC-784 slice 3: the inference module scope (see
                // ArchitectureTestSupport.loadModuleScope, the single
                // definition) also reads that module's test sources and
                // its build file.
                "core/infrastructure/inference/src/test/**/*.kt",
                "core/infrastructure/inference/src/test/**/*.java",
                "core/infrastructure/inference/build.gradle.kts",
                // ENC-1173 slice 3: TelemetryConsolidationKonsistTest also censuses
                // this shipped module's main sources.
                "local-image-gen-android/src/main/**/*.kt",
                "local-image-gen-android/src/main/**/*.java",
                // ENC-1283: TelemetryConsolidationKonsistTest extended module walk
                // (never walks vendored src/main/cpp).
                "llama-android/src/main/kotlin/**/*.kt",
                "llama-android/src/main/java/**/*.kt",
                "desktop/**/*.kt",
                "macrobenchmark/src/main/**/*.kt",
                "core/domain/build.gradle.kts",
                "core/infrastructure/data/build.gradle.kts",
            )
        },
    )
}
