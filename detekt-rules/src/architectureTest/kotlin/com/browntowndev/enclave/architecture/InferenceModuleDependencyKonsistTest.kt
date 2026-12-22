package com.browntowndev.enclave.architecture

import com.lemonappdev.konsist.api.container.KoScope
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * `:core:infrastructure:inference` module-dependency guard (ENC-784
 * slice 3), consolidated from the hand-rolled `ModuleDependencyTest`
 * that used to live in the inference module's own test sources:
 * no inference source file (main or test, matching the original walk
 * over the module's whole `src` tree) imports
 * `:core:infrastructure:data`, and the inference build file declares
 * no Gradle dependency on the data module. The original display name
 * said "feature:inference"; the test always read its own module's
 * build file, and that is the file guarded here.
 */
class InferenceModuleDependencyKonsistTest {
    private val inferenceScope: KoScope by lazy {
        ArchitectureTestSupport.loadModuleScope("core/infrastructure/inference")
    }

    @Test
    fun `inference AST scope loads main and test sources`() {
        assertTrue(inferenceScope.files.isNotEmpty(), "Expected inference Kotlin files to be loaded")
        assertTrue(
            inferenceScope.files.any { file ->
                ArchitectureTestSupport.normalizedPath(file.path).contains("/src/test/")
            },
            "Expected inference test sources in scope (the original guard walked all of src)",
        )
    }

    @Test
    fun `inference sources do not import core data`() {
        val violations =
            inferenceScope.files.flatMap { file ->
                ArchitectureTestSupport.importFqNames(file)
                    .filter { it.startsWith("com.browntowndev.enclave.core.infrastructure.data") }
                    .map { "${ArchitectureTestSupport.relativePath(file)}: import $it" }
            }
        assertTrue(
            violations.isEmpty(),
            "Found ${violations.size} import(s) from core.data in :core:infrastructure:inference:\n" +
                violations.joinToString("\n"),
        )
    }

    @Test
    fun `inference build file does not declare core data dependency`() {
        val content =
            ArchitectureTestSupport.repoFileText("core/infrastructure/inference/build.gradle.kts")
        assertFalse(
            content.contains("""project(":core:infrastructure:data")"""),
            "build.gradle.kts must not declare project(\":core:infrastructure:data\") dependency",
        )
    }
}
