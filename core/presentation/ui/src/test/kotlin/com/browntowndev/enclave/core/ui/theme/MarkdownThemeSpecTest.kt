package com.browntowndev.enclave.core.ui.theme

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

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
            assertEquals(18.dp, theme.padding.block)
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
            assertEquals(13.sp, theme.typography.inlineCode.fontSize)
            assertEquals(20.sp, theme.typography.inlineCode.lineHeight)

            val padding = theme.padding.codeBlock
            assertEquals(12.dp, padding.calculateLeftPadding(LayoutDirection.Ltr))
            assertEquals(12.dp, padding.calculateRightPadding(LayoutDirection.Ltr))
            assertEquals(8.dp, padding.calculateTopPadding())
            assertEquals(8.dp, padding.calculateBottomPadding())
            assertEquals(8.dp, theme.dimens.codeBackgroundCornerSize)
        }
    }
}
