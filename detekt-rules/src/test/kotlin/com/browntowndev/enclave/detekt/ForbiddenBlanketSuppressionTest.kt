package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// ENC-779 ShieldOverlay allowlist tests for ForbiddenBlanketSuppression, moved out of EnclaveRulesTest.
class ForbiddenBlanketSuppressionTest {
    private fun blanketSuppressionFindings(
        relativePath: String,
        code: String,
    ): Int = countFindings(ForbiddenBlanketSuppression(Config.empty), relativePath, code)

    @Test
    fun blanketSuppression_allowsRawColorSuppressionInShieldOverlay() {
        val findings =
            blanketSuppressionFindings(
                "feature/chat/src/main/kotlin/com/browntowndev/enclave/feature/chat/components/ShieldOverlay.kt",
                """
                @Suppress("ForbiddenRawColorLiteralInFeatures")
                class Probe
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun blanketSuppression_flagsRawColorSuppressionOutsideShieldOverlay() {
        val findings =
            blanketSuppressionFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                @Suppress("ForbiddenRawColorLiteralInFeatures")
                class Probe
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun blanketSuppression_flagsDifferentEnclaveRuleInShieldOverlay() {
        val findings =
            blanketSuppressionFindings(
                "feature/chat/src/main/kotlin/com/browntowndev/enclave/feature/chat/components/ShieldOverlay.kt",
                """
                @Suppress("ForbiddenDomainLogging")
                class Probe
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun blanketSuppression_allowsRunBlockingSuppressionInSanctionedBridgeFile() {
        // ENC-780: TtsDataSource is a sanctioned synchronous bridge.
        val findings =
            blanketSuppressionFindings(
                "app/src/main/kotlin/com/browntowndev/enclave/app/tts/TtsDataSource.kt",
                """
                @Suppress("ForbiddenProductionRunBlockingAndRawScope")
                class Probe
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun blanketSuppression_allowsRunBlockingSuppressionInSanctionedServiceFile() {
        // ENC-780: the moa InferenceService is a sanctioned scope owner.
        val findings =
            blanketSuppressionFindings(
                "feature/moa-pipeline-worker/src/main/kotlin/com/browntowndev/enclave/feature/moa/service/InferenceService.kt",
                """
                @Suppress("ForbiddenProductionRunBlockingAndRawScope")
                class Probe
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun blanketSuppression_flagsRunBlockingSuppressionOutsideSanctionedFiles() {
        val findings =
            blanketSuppressionFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                @Suppress("ForbiddenProductionRunBlockingAndRawScope")
                class Probe
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun blanketSuppression_flagsDifferentEnclaveRuleInSanctionedBridgeFile() {
        val findings =
            blanketSuppressionFindings(
                "app/src/main/kotlin/com/browntowndev/enclave/app/tts/TtsDataSource.kt",
                """
                @Suppress("ForbiddenDomainLogging")
                class Probe
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun blanketSuppression_flagsTypographySuppressionInFormerlyExemptIndicatorFile() {
        // ENC-782: the typography/shape exemptions were removed; the
        // preserved values are theme tokens now, so the suppression is
        // flagged like any other enclave-rule suppression.
        val findings =
            blanketSuppressionFindings(
                "feature/chat/src/main/kotlin/com/browntowndev/enclave/feature/chat/components/EngineLoadingIndicator.kt",
                """
                @Suppress("ForbiddenRawTypographyAndShapeLiteralsInFeatures")
                class Probe
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }
}
