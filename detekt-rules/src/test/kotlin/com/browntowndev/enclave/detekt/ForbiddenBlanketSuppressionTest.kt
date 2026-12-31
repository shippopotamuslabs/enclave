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
    fun blanketSuppression_flagsRunBlockingSuppressionEvenInFormerlySanctionedFile() {
        // ENC-780: the runBlocking/raw-scope sanction lives inside
        // ForbiddenProductionRunBlockingAndRawScope itself, so suppressing
        // that rule is flagged like any other enclave-rule suppression.
        val findings =
            blanketSuppressionFindings(
                "app/src/main/kotlin/com/browntowndev/enclave/app/tts/TtsDataSource.kt",
                """
                @Suppress("ForbiddenProductionRunBlockingAndRawScope")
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

    @Test
    fun blanketSuppression_flagsComplexitySuppressionOnAViewModel() {
        val findings =
            blanketSuppressionFindings(
                "feature/download/src/main/kotlin/com/browntowndev/enclave/feature/download/ProbeViewModel.kt",
                """
                abstract class ViewModel
                @Suppress("LargeClass", "TooManyFunctions")
                class ProbeViewModel : ViewModel()
                """.trimIndent(),
            )
        assertEquals(2, findings)
    }

    @Test
    fun blanketSuppression_flagsConstructorComplexitySuppressionOnAViewModel() {
        val findings =
            blanketSuppressionFindings(
                "feature/download/src/main/kotlin/com/browntowndev/enclave/feature/download/ProbeViewModel.kt",
                """
                abstract class ViewModel
                class ProbeViewModel
                    // ENC-1431: test fixture mirrors ctor suppression under test.
                    @Suppress("LongParameterList")
                    constructor() : ViewModel()
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun blanketSuppression_allowsComplexitySuppressionOnAllowlistedViewModel() {
        val findings =
            blanketSuppressionFindings(
                "feature/settings/src/main/kotlin/com/browntowndev/enclave/feature/settings/SettingsViewModel.kt",
                """
                abstract class ViewModel
                @Suppress("LargeClass", "TooManyFunctions", "LongParameterList")
                class SettingsViewModel : ViewModel()
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun blanketSuppression_allowsComplexitySuppressionOnANonViewModel() {
        val findings =
            blanketSuppressionFindings(
                "feature/chat/src/main/kotlin/com/browntowndev/enclave/feature/chat/Probe.kt",
                """
                @Suppress("LargeClass", "TooManyFunctions", "LongParameterList")
                class Probe
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun blanketSuppression_flagsComplexitySuppressionOnOuterClassContainingViewModel() {
        val findings =
            blanketSuppressionFindings(
                "feature/download/src/main/kotlin/com/browntowndev/enclave/feature/download/Probe.kt",
                """
                abstract class ViewModel
                @Suppress("LargeClass")
                class Outer {
                    class ProbeViewModel : ViewModel()
                }
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun blanketSuppression_flagsEveryRegisteredEnclaveRule() {
        val path = "feature/download/src/main/kotlin/com/browntowndev/enclave/feature/download/Probe.kt"
        // Detekt drops this rule's own findings when the snippet suppresses
        // ForbiddenBlanketSuppression by name, so that id cannot show a hit.
        EnclaveRuleSetProvider.registeredRuleIds()
            .filter { ruleId -> ruleId != "ForbiddenBlanketSuppression" }
            .forEach { ruleId ->
            val findings =
                blanketSuppressionFindings(
                    path,
                    """
                    @Suppress("$ruleId")
                    class Probe
                    """.trimIndent(),
                )
            assertEquals(1, findings, ruleId)
        }
    }

    @Test
    fun blanketSuppression_flagsFileLevelComplexitySuppressionInAViewModelFile() {
        val findings =
            blanketSuppressionFindings(
                "feature/download/src/main/kotlin/com/browntowndev/enclave/feature/download/ProbeViewModel.kt",
                """
                @file:Suppress("LargeClass")

                abstract class ViewModel
                class ProbeViewModel : ViewModel()
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }
}
