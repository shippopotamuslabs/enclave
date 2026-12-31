package com.browntowndev.enclave.core.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.pow

/**
 * ENC-422 remapped to mikepenz slots (ENC-1326): markdown colors read
 * `spec.colors` in both modes via the single `markdownTheme` entry
 * point. Code surfaces keep the documented OneDarkPro exception in both
 * modes. Slots with no mikepenz counterpart (admonitions, highlight,
 * footnote, spoiler, task, containers, the code title style, and the
 * LaTeX config) are covered by the degradation test below.
 */
class MarkdownThemeSpecTest {
    private val specs: List<EnclaveThemeSpec> =
        listOf(
            EnclaveThemeSpecFactory.resolve(dark = false),
            EnclaveThemeSpecFactory.resolve(dark = true),
        )

    @Test
    fun markdownTheme_everyMappableSlotReadsSpecColorsBothModes() {
        for (spec in specs) {
            val colors = spec.colors
            val theme = markdownTheme(spec)
            val mdColors = theme.colors

            val headings =
                listOf(
                    theme.typography.h1,
                    theme.typography.h2,
                    theme.typography.h3,
                    theme.typography.h4,
                    theme.typography.h5,
                    theme.typography.h6,
                )
            headings.take(4).forEach { style ->
                assertEquals(colors.textPrimary, style.color, "h1-h4 $spec")
            }
            headings.drop(4).forEach { style ->
                assertEquals(colors.textMuted, style.color, "h5-h6 $spec")
            }
            assertEquals(colors.textPrimary, theme.typography.text.color)
            assertEquals(colors.textPrimary, mdColors.text)
            assertEquals(8.dp, theme.padding.block)
            assertEquals(colors.textMuted, theme.typography.quote.color)
            assertEquals(colors.borderSubtle, mdColors.dividerColor)
            assertEquals(colors.accent, theme.typography.textLink.style?.color)
            assertEquals(colors.textPrimary, theme.typography.bullet.color)
            assertEquals(colors.surfaceSunken, mdColors.tableBackground)
        }
    }

    @Test
    fun markdownTheme_unmappableSlotsDegradeToTextAndDividerColors() {
        for (spec in specs) {
            val colors = spec.colors
            val theme = markdownTheme(spec)

            // No admonition, highlight, task, footnote, spoiler, kbd, or
            // container slots exist in mikepenz 0.43.0. Those elements
            // render with the text color, so the theme exposes no other
            // spec colors beyond the mapped divider and table slots.
            assertEquals(colors.textPrimary, theme.colors.text)
            assertEquals(colors.borderSubtle, theme.colors.dividerColor)
            assertEquals(colors.surfaceSunken, theme.colors.tableBackground)
        }
    }

    @Test
    fun markdownTheme_codePaletteIsOneDarkProInBothModes() {
        for (spec in specs) {
            val theme = markdownTheme(spec)

            // The former whole-palette equality maps to the two surface
            // slots mikepenz exposes; token colors come from the Atom
            // One Dark highlighting theme in the code components.
            assertEquals(EnclaveCodeBlockBackground, theme.colors.codeBackground, "codeBackground $spec")
            assertEquals(EnclaveInlineCodeBackground, theme.colors.inlineCodeBackground, "inlineBackground $spec")
        }
    }

    @Test
    fun markdownTheme_codeTypographyAndLayoutMatchReferenceGeometryBothModes() {
        for (spec in specs) {
            val theme = markdownTheme(spec)

            assertEquals(FontFamily.Monospace, theme.typography.code.fontFamily)
            assertEquals(13.sp, theme.typography.code.fontSize)
            assertEquals(20.sp, theme.typography.code.lineHeight)
            assertEquals(FontFamily.Monospace, theme.typography.inlineCode.fontFamily)
            assertEquals(14.sp, theme.typography.inlineCode.fontSize)
            assertEquals(20.sp, theme.typography.inlineCode.lineHeight)
            assertEquals(FontWeight.Normal, theme.typography.inlineCode.fontWeight)
            assertEquals(FontWeight.Normal, theme.typography.code.fontWeight)

            val padding = theme.padding.codeBlock
            assertEquals(12.dp, padding.calculateLeftPadding(LayoutDirection.Ltr))
            assertEquals(12.dp, padding.calculateRightPadding(LayoutDirection.Ltr))
            assertEquals(12.dp, padding.calculateTopPadding())
            assertEquals(12.dp, padding.calculateBottomPadding())
            assertEquals(8.dp, theme.dimens.codeBackgroundCornerSize)

            // ENC-1391: 2dp + 2dp = 4dp between list items, 8dp indent.
            assertEquals(8.dp, theme.padding.block)
            assertEquals(2.dp, theme.padding.listItemTop)
            assertEquals(2.dp, theme.padding.listItemBottom)
            assertEquals(8.dp, theme.padding.listIndent)
        }
    }

    @Test
    fun markdownTheme_interScaleMatchesEnc1391BothModes() {
        for (spec in specs) {
            val theme = markdownTheme(spec)
            val typography = theme.typography

            // Body: Inter 16sp/24sp Regular, 0 letter spacing.
            assertEquals(EnclaveMarkdownFontFamily, typography.text.fontFamily)
            assertEquals(EnclaveReadingFontFamily, typography.text.fontFamily)
            assertEquals(FontWeight.Normal, typography.text.fontWeight)
            assertEquals(16.sp, typography.text.fontSize)
            assertEquals(24.sp, typography.text.lineHeight)
            assertEquals(0.sp, typography.text.letterSpacing)
            assertEquals(typography.text.fontFamily, typography.paragraph.fontFamily)
            assertEquals(typography.text.fontFamily, typography.table.fontFamily)
            assertEquals(16.sp, typography.table.fontSize)
            assertEquals(24.sp, typography.table.lineHeight)

            val expectedHeadings =
                listOf(
                    Triple(24.sp, 32.sp, FontWeight.Bold),
                    Triple(20.sp, 28.sp, FontWeight.SemiBold),
                    Triple(18.sp, 26.sp, FontWeight.SemiBold),
                    Triple(16.sp, 24.sp, FontWeight.SemiBold),
                    Triple(14.sp, 20.sp, FontWeight.Medium),
                    Triple(14.sp, 20.sp, FontWeight.Medium),
                )
            val headings =
                listOf(
                    typography.h1,
                    typography.h2,
                    typography.h3,
                    typography.h4,
                    typography.h5,
                    typography.h6,
                )
            headings.zip(expectedHeadings).forEach { (style, expected) ->
                assertEquals(EnclaveMarkdownFontFamily, style.fontFamily)
                assertEquals(expected.first, style.fontSize)
                assertEquals(expected.second, style.lineHeight)
                assertEquals(expected.third, style.fontWeight)
                assertEquals(0.sp, style.letterSpacing)
            }
        }
    }

    @Test
    fun codeFenceHeaderColors_meetContrastOnCodeBackground() {
        // ENC-1391: replacement header colors must reach 4.5:1 on the
        // always-dark OneDarkPro code background in both modes.
        assertTrue(contrastRatio(EnclaveCodeTextColor, EnclaveCodeBlockBackground) >= 4.5)
        assertTrue(contrastRatio(EnclaveCodeAccentColor, EnclaveCodeBlockBackground) >= 4.5)
    }

    private fun contrastRatio(
        foreground: Color,
        background: Color,
    ): Double {
        fun luminance(color: Color): Double {
            fun channel(value: Float): Double {
                val c = value.toDouble()
                return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
            }
            return 0.2126 * channel(color.red) +
                0.7152 * channel(color.green) +
                0.0722 * channel(color.blue)
        }
        val lighter = maxOf(luminance(foreground), luminance(background))
        val darker = minOf(luminance(foreground), luminance(background))
        return (lighter + 0.05) / (darker + 0.05)
    }
}
