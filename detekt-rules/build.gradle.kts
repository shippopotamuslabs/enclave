plugins {
    id("org.jetbrains.kotlin.jvm")
}

group = "com.browntowndev.enclave"
version = "1.0.0"

val architectureTest = sourceSets.create("architectureTest") {
    kotlin.srcDir("src/architectureTest/kotlin")
}

val architectureTestImplementation: Configuration = configurations.getByName("architectureTestImplementation")
val architectureTestRuntimeOnly: Configuration = configurations.getByName("architectureTestRuntimeOnly")

dependencies {
    compileOnly("io.gitlab.arturbosch.detekt:detekt-api:1.23.8")
    testImplementation("io.gitlab.arturbosch.detekt:detekt-api:1.23.8")
    testImplementation("io.gitlab.arturbosch.detekt:detekt-parser:1.23.8")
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
    systemProperty("enclave.repoRoot", rootProject.projectDir.absolutePath)
    inputs.files(
        rootProject.fileTree(rootProject.projectDir) {
            include(
                "app/src/main/**/*.kt",
                "feature/*/src/main/**/*.kt",
                "core/domain/src/main/**/*.kt",
                "core/application/src/main/**/*.kt",
                "core/infrastructure/*/src/main/**/*.kt",
                "core/presentation/ui/src/main/**/*.kt",
                "core/support/*/src/main/**/*.kt",
            )
        },
    )
}
