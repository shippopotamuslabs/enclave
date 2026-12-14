package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// ENC-779 tests for ForbiddenRawColorLiteralInFeatures, moved out of EnclaveRulesTest.
class ForbiddenRawColorLiteralInFeaturesTest {
    private fun rawColorFindings(
        relativePath: String,
        code: String,
    ): Int = countFindings(ForbiddenRawColorLiteralInFeatures(Config.empty), relativePath, code)

    @Test
    fun rawColor_flagsHexLiteralInFeatures() {
        val findings =
            rawColorFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                fun f(): Any = Color(0xFF112233)
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun rawColor_flagsNamedColorsInFeatures() {
        val findings =
            rawColorFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                fun f(): Any = listOf(Color.White, Color.Black, Color.Red, Color.Magenta, Color.LightGray)
                """.trimIndent(),
            )
        assertEquals(5, findings)
    }

    @Test
    fun rawColor_flagsFullyQualifiedNamedColorInFeatures() {
        val findings =
            rawColorFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                fun f(): Any = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.4f)
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun rawColor_allowsTransparentAndUnspecifiedInFeatures() {
        val findings =
            rawColorFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                fun f(): Any = listOf(Color.Transparent, Color.Unspecified)
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun rawColor_allowsNamedColorsInCoreUiTheme() {
        val findings =
            rawColorFindings(
                "core/presentation/ui/src/main/kotlin/com/browntowndev/enclave/core/ui/theme/Probe.kt",
                """
                fun f(): Any = Color.White
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun rawColor_allowsNamedColorsInScreenshotFixtures() {
        val findings =
            rawColorFindings(
                "feature/settings/src/screenshotTest/kotlin/ProbeScreenshotTest.kt",
                """
                fun f(): Any = listOf(Color.LightGray, Color.Gray)
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun rawColor_ignoresUnrelatedReceiverWithSameMemberName() {
        val findings =
            rawColorFindings(
                "feature/chat/src/main/kotlin/Probe.kt",
                """
                class Palette { val White: Int = 1 }
                fun f(palette: Palette): Int = palette.White
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun rawColor_allowsHexLiteralInScreenshotFixtures() {
        val findings =
            rawColorFindings(
                "feature/settings/src/screenshotTest/kotlin/ProbeScreenshotTest.kt",
                """
                fun f(): Any = Color(0xFF112233)
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }
}
