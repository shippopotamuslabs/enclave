package com.browntowndev.enclave.core.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class EnclaveTypographySpecTest {
    @Test
    fun neoSpec_carriesPlexUiFamilyAndSerifReadingFamilyBothModes() {
        val dark = NeoBrutalistSpec.resolve(dark = true)
        val light = NeoBrutalistSpec.resolve(dark = false)

        assertEquals(EnclaveUiFontFamily, dark.typography.uiFontFamily)
        assertEquals(EnclaveUiFontFamily, light.typography.uiFontFamily)
        assertEquals(EnclaveReadingFontFamily, dark.typography.readingTextStyle.fontFamily)
        assertEquals(EnclaveReadingFontFamily, light.typography.readingTextStyle.fontFamily)
    }

    @Test
    fun tonalSpec_carriesSystemSansUiFamilyAndSerifReadingFamilyBothModes() {
        val dark = TonalSpec.resolve(dark = true)
        val light = TonalSpec.resolve(dark = false)

        assertEquals(FontFamily.Default, dark.typography.uiFontFamily)
        assertEquals(FontFamily.Default, light.typography.uiFontFamily)
        assertEquals(EnclaveReadingFontFamily, dark.typography.readingTextStyle.fontFamily)
        assertEquals(EnclaveReadingFontFamily, light.typography.readingTextStyle.fontFamily)
    }

    @Test
    fun readingTextStyle_bothFamiliesMatchLlmBody16Over26() {
        for (spec in listOf(NeoBrutalistSpec.resolve(dark = true), TonalSpec.resolve(dark = false))) {
            val reading = spec.typography.readingTextStyle
            assertEquals(EnclaveReadingFontFamily, reading.fontFamily)
            assertEquals(FontWeight.Normal, reading.fontWeight)
            assertEquals(16.sp, reading.fontSize)
            assertEquals(26.sp, reading.lineHeight)
            assertEquals(0.sp, reading.letterSpacing)
            assertSame(LlmBodyTextStyle, reading)
            assertEquals(LlmBodyTextStyle.fontFamily, reading.fontFamily)
            assertEquals(LlmBodyTextStyle.fontSize, reading.fontSize)
            assertEquals(LlmBodyTextStyle.lineHeight, reading.lineHeight)
        }
    }

    @Test
    fun preservedOffScaleTokens_bothFamiliesCarryEnc782Values() {
        // ENC-782: the preserved feature values live in the theme layer as
        // named tokens, identical in both families, so rendering is unchanged.
        for (spec in listOf(NeoBrutalistSpec.resolve(dark = true), TonalSpec.resolve(dark = false))) {
            val typography = spec.typography
            assertEquals(15.sp, typography.chatIndicator.fontSize)
            assertEquals(FontWeight.SemiBold, typography.chatIndicator.fontWeight)
            assertEquals(typography.titleMedium.lineHeight, typography.chatIndicator.lineHeight)
            assertEquals(10.sp, typography.artifactBadge.fontSize)
            assertEquals(FontWeight.Black, typography.artifactBadge.fontWeight)
            assertEquals(0.2.sp, typography.toolCallLetterSpacing)
            assertEquals(1.sp, typography.onboardingHeadingLetterSpacing)
            assertEquals(0.5.sp, typography.onboardingSubheadingLetterSpacing)
            assertEquals(0.8.sp, typography.statLabelLetterSpacing)
        }
        assertEquals(18.sp, LlmAssistantBodyTextStyle.fontSize)
        assertEquals(29.sp, LlmAssistantBodyTextStyle.lineHeight)
        assertEquals(LlmBodyTextStyle.fontFamily, LlmAssistantBodyTextStyle.fontFamily)
        assertEquals(LlmBodyTextStyle.fontWeight, LlmAssistantBodyTextStyle.fontWeight)
        assertEquals(LlmBodyTextStyle.letterSpacing, LlmAssistantBodyTextStyle.letterSpacing)
    }

    @Test
    fun neoBridgeTypography_matchesFormerTypeKtValuesVerbatim() {
        val typography = TypographyResolver.resolve(NeoBrutalistSpec.resolve(dark = true))

        fun assertStyle(
            style: TextStyle,
            weight: FontWeight,
            size: Int,
            lineHeight: Int,
        ) {
            assertEquals(EnclaveUiFontFamily, style.fontFamily)
            assertEquals(weight, style.fontWeight)
            assertEquals(size.sp, style.fontSize)
            assertEquals(lineHeight.sp, style.lineHeight)
            assertEquals(0.sp, style.letterSpacing)
        }

        // Display roles pinned to the former M3 defaults (baseline Typography()).
        assertEquals(57.sp, typography.displayLarge.fontSize)
        assertEquals(64.sp, typography.displayLarge.lineHeight)
        assertEquals(FontWeight.Normal, typography.displayLarge.fontWeight)
        assertEquals(45.sp, typography.displayMedium.fontSize)
        assertEquals(52.sp, typography.displayMedium.lineHeight)
        assertEquals(36.sp, typography.displaySmall.fontSize)
        assertEquals(44.sp, typography.displaySmall.lineHeight)
        val baseline = androidx.compose.material3.Typography()
        assertEquals(baseline.displayLarge.fontSize, typography.displayLarge.fontSize)
        assertEquals(baseline.displayLarge.lineHeight, typography.displayLarge.lineHeight)
        assertEquals(baseline.displayLarge.fontWeight, typography.displayLarge.fontWeight)
        assertEquals(baseline.displayLarge.letterSpacing, typography.displayLarge.letterSpacing)
        assertEquals(baseline.displayMedium.fontSize, typography.displayMedium.fontSize)
        assertEquals(baseline.displaySmall.fontSize, typography.displaySmall.fontSize)
        assertStyle(typography.headlineLarge, FontWeight.Bold, 28, 36)
        assertStyle(typography.headlineMedium, FontWeight.Bold, 24, 32)
        assertStyle(typography.headlineSmall, FontWeight.Bold, 22, 30)
        assertStyle(typography.titleLarge, FontWeight.Bold, 20, 28)
        assertStyle(typography.titleMedium, FontWeight.Medium, 16, 24)
        assertStyle(typography.titleSmall, FontWeight.Medium, 14, 20)
        assertStyle(typography.bodyLarge, FontWeight.Normal, 16, 24)
        assertStyle(typography.bodyMedium, FontWeight.Normal, 14, 20)
        assertStyle(typography.bodySmall, FontWeight.Normal, 12, 16)
        assertStyle(typography.labelLarge, FontWeight.Bold, 14, 20)
        assertStyle(typography.labelMedium, FontWeight.Medium, 12, 16)
        assertStyle(typography.labelSmall, FontWeight.Medium, 11, 16)
    }

    @Test
    fun tonalBridgeTypography_usesSystemSansAndGospelScale() {
        val typography = TypographyResolver.resolve(TonalSpec.resolve(dark = true))

        fun assertStyle(
            style: TextStyle,
            weight: FontWeight,
            size: Int,
            lineHeight: Int,
            letterSpacing: Float = 0f,
        ) {
            assertEquals(FontFamily.Default, style.fontFamily)
            assertEquals(weight, style.fontWeight)
            assertEquals(size.sp, style.fontSize)
            assertEquals(lineHeight.sp, style.lineHeight)
            assertEquals(letterSpacing.sp, style.letterSpacing)
        }

        assertStyle(typography.displayLarge, FontWeight.Normal, 57, 64, -0.25f)
        assertStyle(typography.displayMedium, FontWeight.Normal, 45, 52)
        assertStyle(typography.displaySmall, FontWeight.Normal, 36, 44)
        assertStyle(typography.headlineLarge, FontWeight.Normal, 32, 40)
        assertStyle(typography.headlineMedium, FontWeight.Normal, 28, 36)
        assertStyle(typography.headlineSmall, FontWeight.Normal, 24, 32)
        assertStyle(typography.titleLarge, FontWeight.SemiBold, 22, 28)
        assertStyle(typography.titleMedium, FontWeight.Medium, 16, 24)
        assertStyle(typography.bodyLarge, FontWeight.Normal, 16, 24)
        assertStyle(typography.bodySmall, FontWeight.Normal, 12, 16, 0.15f)
        assertStyle(typography.labelLarge, FontWeight.Medium, 14, 20)
        assertStyle(typography.labelSmall, FontWeight.Medium, 11, 16)
    }

    @Test
    fun markdownThemeFromSpec_usesSpecReadingFamilyInDarkAndLightModes() {
        // A spec whose reading family is deliberately not the global Serif
        // constant proves the markdown themes read the spec, not globals.
        val customReading =
            TextStyle(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Normal,
                fontSize = 16.sp,
                lineHeight = 26.sp,
                letterSpacing = 0.sp,
            )
        val tonalDark = TonalSpec.resolve(dark = true)
        val darkSpec =
            tonalDark.copy(
                typography =
                    tonalDark.typography.copy(
                        readingTextStyle = customReading,
                    ),
            )
        val tonalLight = TonalSpec.resolve(dark = false)
        val lightSpec =
            tonalLight.copy(
                typography =
                    tonalLight.typography.copy(
                        readingTextStyle = customReading,
                    ),
            )

        val darkTheme = markdownTheme(darkSpec)
        assertEquals(FontFamily.Monospace, darkTheme.typography.text.fontFamily)
        assertEquals(FontFamily.Monospace, darkTheme.typography.h1.fontFamily)
        // Heading sizes follow the spec-derived (Tonal/Gospel) scale, not Neo Type.kt.
        assertEquals(32.sp, darkTheme.typography.h1.fontSize)

        val lightTheme = markdownTheme(lightSpec)
        assertEquals(FontFamily.Monospace, lightTheme.typography.text.fontFamily)
        assertEquals(FontFamily.Monospace, lightTheme.typography.h1.fontFamily)
        assertEquals(32.sp, lightTheme.typography.h1.fontSize)
    }

    @Test
    fun markdownThemeFromNeoSpec_keepsFormerHeadingSizesAndSerifFamily() {
        val darkTheme = markdownTheme(NeoBrutalistSpec.resolve(dark = true))
        assertEquals(EnclaveReadingFontFamily, darkTheme.typography.text.fontFamily)
        assertEquals(EnclaveReadingFontFamily, darkTheme.typography.h1.fontFamily)
        assertEquals(28.sp, darkTheme.typography.h1.fontSize)

        val lightTheme = markdownTheme(NeoBrutalistSpec.resolve(dark = false))
        assertEquals(EnclaveReadingFontFamily, lightTheme.typography.text.fontFamily)
        assertEquals(28.sp, lightTheme.typography.h1.fontSize)
    }
}
