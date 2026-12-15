package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// ENC-780: per-rule tests for ForbiddenProductionRunBlockingAndRawScope.
class ForbiddenProductionRunBlockingAndRawScopeTest {
    private fun findings(
        relativePath: String,
        code: String,
    ): Int = countFindings(ForbiddenProductionRunBlockingAndRawScope(Config.empty), relativePath, code)

    @Test
    fun runBlocking_flagsCallInMainSources() {
        val findings =
            findings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                fun f() { runBlocking { } }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun runBlocking_flagsImportInMainSources() {
        val findings =
            findings(
                "core/infrastructure/data/src/main/kotlin/Probe.kt",
                """
                import kotlinx.coroutines.runBlocking
                fun f() = Unit
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun runBlocking_flagsImportAndCallInMainSources() {
        val findings =
            findings(
                "core/infrastructure/data/src/main/kotlin/Probe.kt",
                """
                import kotlinx.coroutines.runBlocking
                fun f() { runBlocking { } }
                """.trimIndent(),
            )
        assertEquals(2, findings)
    }

    @Test
    fun runBlocking_flagsFullyQualifiedCallInMainSources() {
        val findings =
            findings(
                "app/src/main/kotlin/Probe.kt",
                """
                fun f() { kotlinx.coroutines.runBlocking { } }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun runBlocking_allowsCallInTestSources() {
        val findings =
            findings(
                "feature/chat/src/test/kotlin/ProbeTest.kt",
                """
                import kotlinx.coroutines.runBlocking
                fun f() { runBlocking { } }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun rawScope_flagsConstructionInMainSources() {
        val findings =
            findings(
                "core/infrastructure/data/src/main/kotlin/Probe.kt",
                """
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun rawScope_flagsFullyQualifiedConstructionInMainSources() {
        val findings =
            findings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                val scope = kotlinx.coroutines.CoroutineScope(Dispatchers.IO)
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun rawScope_allowsConstructionInTestSources() {
        val findings =
            findings(
                "core/application/src/test/kotlin/ProbeTest.kt",
                """
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun rawScope_allowsRescopingCallersContext() {
        // ENC-780: CoroutineScope(coroutineContext) inside a suspend
        // function inherits the caller's job/dispatcher and preserves
        // structured concurrency.
        val findings =
            findings(
                "core/application/src/main/kotlin/Probe.kt",
                """
                suspend fun f() { CoroutineScope(coroutineContext).launch { } }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun rawScope_allowsFullyQualifiedRescopingCallersContext() {
        val findings =
            findings(
                "core/infrastructure/inference/src/main/kotlin/Probe.kt",
                """
                suspend fun f() { kotlinx.coroutines.CoroutineScope(coroutineContext).launch { } }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun rawScope_flagsRescopingWithExtraContext() {
        val findings =
            findings(
                "core/application/src/main/kotlin/Probe.kt",
                """
                suspend fun f() { CoroutineScope(coroutineContext + Dispatchers.IO).launch { } }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun rawScope_allowsProvidesFunctionConstruction() {
        // DI provider modules construct the scope they hand out
        // (DataModule.provideApplicationScope).
        val findings =
            findings(
                "core/infrastructure/data/src/main/kotlin/DataModule.kt",
                """
                object DataModule {
                    @Provides
                    fun provideApplicationScope(): CoroutineScope =
                        CoroutineScope(SupervisorJob() + Dispatchers.Default)
                }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun rawScope_allowsRememberCoroutineScope() {
        val findings =
            findings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                fun f() { val scope = rememberCoroutineScope() }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun sanctionedFile_allowsRunBlockingCallWithoutSuppress() {
        // ENC-780: TtsDataSource is a sanctioned synchronous bridge; the
        // sanction lives inside the rule, so no @Suppress is needed.
        val findings =
            findings(
                "app/src/main/kotlin/com/browntowndev/enclave/app/tts/TtsDataSource.kt",
                """
                import kotlinx.coroutines.runBlocking
                class Probe {
                    fun f() { runBlocking { } }
                }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun sanctionedFile_allowsRunBlockingImportWithoutSuppress() {
        val findings =
            findings(
                "core/infrastructure/data/src/main/kotlin/com/browntowndev/enclave/core/infrastructure/data/inference/RoomCommittedInferencePromptStore.kt",
                """
                import kotlinx.coroutines.runBlocking
                fun f() = Unit
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun sanctionedFile_allowsRawScopeWithoutSuppress() {
        // ENC-780: ChatInferenceService is a sanctioned lifecycle-owned
        // scope owner; the sanction lives inside the rule.
        val findings =
            findings(
                "feature/chat-inference-service/src/main/kotlin/com/browntowndev/enclave/feature/chat/service/ChatInferenceService.kt",
                """
                class Probe {
                    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
                }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun nonSanctionedFile_flagsSameCodeThatSanctionedFileAllows() {
        val findings =
            findings(
                "app/src/main/kotlin/Probe.kt",
                """
                import kotlinx.coroutines.runBlocking
                class Probe {
                    fun f() { runBlocking { } }
                }
                """.trimIndent(),
            )
        assertEquals(2, findings)
    }

    @Test
    fun nonSanctionedFile_suppressAnnotationIsHonouredByDetektCore() {
        // ENC-780: detekt core itself honours @Suppress("<rule id>") on an
        // annotated element, so this rule reports nothing for the call.
        // The guard against abusing that suppression is
        // ForbiddenBlanketSuppression, which flags suppressions of enclave
        // rules outside its own allowlist (covered by its test file).
        val findings =
            findings(
                "app/src/main/kotlin/Probe.kt",
                """
                @Suppress("ForbiddenProductionRunBlockingAndRawScope")
                class Probe {
                    fun f() { runBlocking { } }
                }
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun sanctionedSite_differentRuleSuppressionDoesNotSanction() {
        val findings =
            findings(
                "app/src/main/kotlin/Probe.kt",
                """
                @Suppress("ForbiddenDomainLogging")
                class Probe {
                    fun f() { runBlocking { } }
                }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }
}
