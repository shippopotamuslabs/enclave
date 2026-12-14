package com.browntowndev.enclave.detekt

import io.gitlab.arturbosch.detekt.api.Config
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// ENC-782 tests for ForbiddenRawTypographyAndShapeLiteralsInFeatures,
// in its own per-rule file.
class ForbiddenRawTypographyAndShapeLiteralsInFeaturesTest {
    private fun typographyShapeFindings(
        relativePath: String,
        code: String,
    ): Int =
        countFindings(
            ForbiddenRawTypographyAndShapeLiteralsInFeatures(Config.empty),
            relativePath,
            code,
        )

    private val featurePath = "feature/chat/src/main/kotlin/Probe.kt"

    @Test
    fun rawTypography_flagsSpLiteralInFeatures() {
        val findings =
            typographyShapeFindings(
                featurePath,
                """
                fun f(): Any = 15.sp
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun rawTypography_flagsDecimalSpLiteralInFeatures() {
        val findings =
            typographyShapeFindings(
                featurePath,
                """
                fun f(): Any = 0.2.sp
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun rawShape_flagsHardcodedRoundedCornerShapeDpInFeatures() {
        val findings =
            typographyShapeFindings(
                featurePath,
                """
                fun f(): Any = RoundedCornerShape(4.dp)
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun rawShape_allowsTokenRoundedCornerShapeInFeatures() {
        val findings =
            typographyShapeFindings(
                featurePath,
                """
                fun f(): Any = RoundedCornerShape(EnclaveThemeAccessor.shapes.smallCorner)
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun rawTypography_allowsSpLiteralInCoreUiTheme() {
        val findings =
            typographyShapeFindings(
                "core/presentation/ui/src/main/kotlin/com/browntowndev/enclave/core/ui/theme/Probe.kt",
                """
                fun f(): Any = 15.sp
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun rawTypography_allowsLiteralsInLockedInputBarFile() {
        val findings =
            typographyShapeFindings(
                "feature/chat/src/main/kotlin/components/InputBar.kt",
                """
                fun f(): Any = listOf(16.sp, RoundedCornerShape(28.dp))
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun rawTypography_ignoresDpLiteralsAndNonNumericSpReceivers() {
        val findings =
            typographyShapeFindings(
                featurePath,
                """
                fun f(size: Int): Any = listOf(4.dp, size.sp)
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun rawTypography_allowsLiteralsInTestSources() {
        val findings =
            typographyShapeFindings(
                "feature/chat/src/test/kotlin/ProbeTest.kt",
                """
                fun f(): Any = listOf(15.sp, RoundedCornerShape(4.dp))
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }

    @Test
    fun rawShape_flagsFullyQualifiedRoundedCornerShapeDpInFeatures() {
        val findings =
            typographyShapeFindings(
                featurePath,
                """
                fun f(): Any = androidx.compose.foundation.shape.RoundedCornerShape(4.dp)
                """.trimIndent(),
            )
        assertEquals(1, findings)
    }

    @Test
    fun rawShape_allowsFullyQualifiedTokenRoundedCornerShapeInFeatures() {
        val findings =
            typographyShapeFindings(
                featurePath,
                """
                fun f(): Any =
                    androidx.compose.foundation.shape.RoundedCornerShape(EnclaveThemeAccessor.shapes.smallCorner)
                """.trimIndent(),
            )
        assertEquals(0, findings)
    }
}
