package com.browntowndev.enclave.architecture

import com.lemonappdev.konsist.api.container.KoScope
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Consolidated source guards (ENC-784 slice 3): the hand-rolled
 * file-walking JUnit tests that used to live inside the modules they
 * guarded, moved into the single architecture gate.
 *
 * - `ModuleDependencyTest` (`:core:infrastructure:inference` test
 *   sources) banned imports of `:core:infrastructure:data` from every
 *   inference source file (main and test, matching the original walk
 *   over the module's whole `src` tree) and banned a Gradle dependency
 *   on the data module in the inference build file. The original
 *   display name said "feature:inference"; the test always read its own
 *   module's build file, and that is the file guarded here.
 * - `MediaGenerationDeadCodeGuardTest` (CLEAN-01..04) and
 *   `MultimediaGenerationDeadCodeGuardTest` (CLEAN-05..07) pinned
 *   removed media-generation symbols at zero occurrences in their
 *   production sources; the CLEAN ids are kept in the test names.
 *
 * The `Telemetry001*TddRedTest` classes are not consolidated: they are
 * TELEMETRY-001 spec tests whose checks are mostly reflection over
 * bound types and fakes, not source guards, so they stay in place.
 */
class SourceGuardKonsistTest {
    private val inferenceScope: KoScope by lazy {
        val root = ArchitectureTestSupport.repoRoot()
        val dirs =
            listOf(
                "core/infrastructure/inference/src/main/kotlin",
                "core/infrastructure/inference/src/main/java",
                "core/infrastructure/inference/src/test/kotlin",
                "core/infrastructure/inference/src/test/java",
            ).map { File(root, it) }.filter { it.isDirectory }
        ArchitectureTestSupport.loadScopes(dirs)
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
        val buildFile =
            File(
                ArchitectureTestSupport.repoRoot(),
                "core/infrastructure/inference/build.gradle.kts",
            )
        assertTrue(buildFile.isFile, "core/infrastructure/inference/build.gradle.kts should exist")
        assertFalse(
            buildFile.readText().contains("""project(":core:infrastructure:data")"""),
            "build.gradle.kts must not declare project(\":core:infrastructure:data\") dependency",
        )
    }

    @Test
    fun `CLEAN-01 to CLEAN-04 MediaToolExecutor stays free of removed media cache symbols`() {
        val source =
            productionSourceText(
                "core/infrastructure/data/src/main/kotlin/com/browntowndev/enclave/" +
                    "core/infrastructure/data/repository/MediaToolExecutor.kt",
            )
        listOf("cacheEphemeralMedia", "addEphemeralMedia", "executeImage(", "GenerateImageUseCase")
            .forEach { symbol ->
                assertEquals(
                    0,
                    source.split(symbol).size - 1,
                    "MediaToolExecutor source must contain zero occurrences of $symbol",
                )
            }
    }

    @Test
    fun `CLEAN-05 to CLEAN-07 MultimediaGenerationService stays free of removed provider ports`() {
        val source =
            productionSourceText(
                "feature/studio-generation-service/src/main/kotlin/com/browntowndev/enclave/" +
                    "feature/studio/service/MultimediaGenerationService.kt",
            )
        listOf("ImageGenerationPort", "VideoGenerationPort", "MediaProviderPort")
            .forEach { symbol ->
                assertEquals(
                    0,
                    source.split(symbol).size - 1,
                    "MultimediaGenerationService source must contain zero occurrences of $symbol",
                )
            }
    }

    private fun productionSourceText(repoRelativePath: String): String {
        val file = File(ArchitectureTestSupport.repoRoot(), repoRelativePath)
        assertTrue(file.isFile, "Production source should exist at $repoRelativePath")
        return file.readText()
    }
}
