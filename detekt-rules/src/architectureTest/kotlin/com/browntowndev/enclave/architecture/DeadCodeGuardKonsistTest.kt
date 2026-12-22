package com.browntowndev.enclave.architecture

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Dead-symbol guards CLEAN-01..07 (ENC-784 slice 3), consolidated from
 * `MediaGenerationDeadCodeGuardTest` and
 * `MultimediaGenerationDeadCodeGuardTest`, which used to live inside
 * the modules they guarded. Each entry pins one removed symbol at zero
 * occurrences in its production source. Symbols are counted over
 * comment/string-stripped text (the canonical gate discipline in
 * [ArchitectureTestSupport.stripCommentsAndStrings]), so a comment or
 * literal merely mentioning a removed symbol does not fail the guard;
 * the originals counted raw text, which no current source relied on
 * (every count was already zero).
 */
class DeadCodeGuardKonsistTest {
    private data class GuardedSymbol(
        val cleanId: String,
        val sourcePath: String,
        val symbol: String,
    )

    private val guardedSymbols =
        listOf(
            GuardedSymbol(
                "CLEAN-01",
                MEDIA_TOOL_EXECUTOR_PATH,
                "cacheEphemeralMedia",
            ),
            GuardedSymbol("CLEAN-02", MEDIA_TOOL_EXECUTOR_PATH, "addEphemeralMedia"),
            GuardedSymbol("CLEAN-03", MEDIA_TOOL_EXECUTOR_PATH, "executeImage("),
            GuardedSymbol("CLEAN-04", MEDIA_TOOL_EXECUTOR_PATH, "GenerateImageUseCase"),
            GuardedSymbol(
                "CLEAN-05",
                MULTIMEDIA_GENERATION_SERVICE_PATH,
                "ImageGenerationPort",
            ),
            GuardedSymbol(
                "CLEAN-06",
                MULTIMEDIA_GENERATION_SERVICE_PATH,
                "VideoGenerationPort",
            ),
            GuardedSymbol("CLEAN-07", MULTIMEDIA_GENERATION_SERVICE_PATH, "MediaProviderPort"),
        )

    @Test
    fun `CLEAN-01 to CLEAN-07 removed media symbols stay absent from production sources`() {
        guardedSymbols.forEach { guarded ->
            assertSourceFreeOfSymbol(guarded)
        }
    }

    private fun assertSourceFreeOfSymbol(guarded: GuardedSymbol) {
        val stripped =
            ArchitectureTestSupport.stripCommentsAndStrings(
                ArchitectureTestSupport.repoFileText(guarded.sourcePath),
            )
        assertEquals(
            0,
            stripped.split(guarded.symbol).size - 1,
            "${guarded.cleanId}: ${guarded.sourcePath} must contain zero occurrences of ${guarded.symbol}",
        )
    }

    private companion object {
        const val MEDIA_TOOL_EXECUTOR_PATH =
            "core/infrastructure/data/src/main/kotlin/com/browntowndev/enclave/" +
                "core/infrastructure/data/repository/MediaToolExecutor.kt"
        const val MULTIMEDIA_GENERATION_SERVICE_PATH =
            "feature/studio-generation-service/src/main/kotlin/com/browntowndev/enclave/" +
                "feature/studio/service/MultimediaGenerationService.kt"
    }
}
