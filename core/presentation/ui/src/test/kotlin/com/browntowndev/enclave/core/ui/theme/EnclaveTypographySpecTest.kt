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
    fun tonalSpec_carriesSystemSansUiFamilyAndInterReadingFamilyBothModes() {
        val dark = TonalSpec.resolve(dark = true)
        val light = TonalSpec.resolve(dark = false)

        assertEquals(FontFamily.Default, dark.typography.uiFontFamily)
        assertEquals(FontFamily.Default, light.typography.uiFontFamily)
        assertEquals(EnclaveMarkdownFontFamily, dark.typography.readingTextStyle.fontFamily)
        assertEquals(EnclaveReadingFontFamily, light.typography.readingTextStyle.fontFamily)
    }

    @Test
    fun readingTextStyle_matchesLlmBody16Over24BothModes() {
        for (spec in listOf(TonalSpec.resolve(dark = true), TonalSpec.resolve(dark = false))) {
            val reading = spec.typography.readingTextStyle
            assertEquals(EnclaveMarkdownFontFamily, reading.fontFamily)
            assertEquals(FontWeight.Normal, reading.fontWeight)
            assertEquals(16.sp, reading.fontSize)
            assertEquals(24.sp, reading.lineHeight)
            assertEquals(0.sp, reading.letterSpacing)
            assertSame(LlmBodyTextStyle, reading)
            assertEquals(LlmBodyTextStyle.fontFamily, reading.fontFamily)
            assertEquals(LlmBodyTextStyle.fontSize, reading.fontSize)
            assertEquals(LlmBodyTextStyle.lineHeight, reading.lineHeight)
        }
    }

    @Test
    fun preservedOffScaleTokens_carryEnc782Values() {
        // ENC-782: the preserved feature values live in the theme layer as
        // named tokens, so rendering is unchanged.
        for (spec in listOf(TonalSpec.resolve(dark = true), TonalSpec.resolve(dark = false))) {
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
        // ENC-1391: the former 18sp/29sp assistant override is gone;
        // assistant Markdown uses the Inter body token (16sp/24sp).
        assertEquals(16.sp, LlmBodyTextStyle.fontSize)
        assertEquals(24.sp, LlmBodyTextStyle.lineHeight)
        assertEquals(EnclaveMarkdownFontFamily, LlmBodyTextStyle.fontFamily)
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
        // A spec whose reading family is deliberately not the global Inter
        // constant proves the markdown themes read the spec, not globals.
        val customReading =
            TextStyle(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Normal,
                fontSize = 16.sp,
                lineHeight = 24.sp,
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
        // Heading sizes follow the ENC-1391 Markdown scale.
        assertEquals(24.sp, darkTheme.typography.h1.fontSize)
        assertEquals(32.sp, darkTheme.typography.h1.lineHeight)
        assertEquals(FontWeight.Bold, darkTheme.typography.h1.fontWeight)

        val lightTheme = markdownTheme(lightSpec)
        assertEquals(FontFamily.Monospace, lightTheme.typography.text.fontFamily)
        assertEquals(FontFamily.Monospace, lightTheme.typography.h1.fontFamily)
        assertEquals(24.sp, lightTheme.typography.h1.fontSize)
        assertEquals(FontWeight.Bold, lightTheme.typography.h1.fontWeight)
    }

}
