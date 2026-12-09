package com.browntowndev.enclave.core.ui.theme

import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * ENC-422: every markdown color reads `spec.colors` for all four
 * family-by-mode combos; mode wrappers delegate to the single entry point.
 */
class MarkdownThemeSpecTest {
    private val specs: List<EnclaveThemeSpec> =
        listOf(
            EnclaveThemeSpecFactory.resolve(EnclaveThemeId.Tonal, dark = false),
            EnclaveThemeSpecFactory.resolve(EnclaveThemeId.Tonal, dark = true),
            EnclaveThemeSpecFactory.resolve(EnclaveThemeId.NeoBrutalist, dark = false),
            EnclaveThemeSpecFactory.resolve(EnclaveThemeId.NeoBrutalist, dark = true),
        )

    @Test
    fun markdownTheme_everySlotReadsSpecColorsAllFourCombos() {
        for (spec in specs) {
            val colors = spec.colors
            val theme = markdownTheme(spec)

            assertEquals(6, theme.headingStyles.size)
            theme.headingStyles.take(4).forEach { style ->
                assertEquals(colors.textPrimary, style.color, "h1-h4 $spec")
            }
            theme.headingStyles.drop(4).forEach { style ->
                assertEquals(colors.textMuted, style.color, "h5-h6 $spec")
            }
            assertEquals(colors.textPrimary, theme.bodyStyle.color)
            assertEquals(colors.textPrimary, theme.inlineCodeStyle.color)
            assertEquals(colors.surfaceSunken, theme.inlineCodeBackground)
            assertEquals(colors.textPrimary, theme.codeBlockStyle.color)
            assertEquals(colors.surfaceSunken, theme.codeBlockBackground)
            assertEquals(18.dp, theme.blockSpacing)
            assertEquals(colors.borderSubtle, theme.blockQuoteBorderColor)
            assertEquals(colors.textMuted, theme.blockQuoteTextColor)
            assertEquals(colors.borderSubtle, theme.dividerColor)
            assertEquals(colors.accent, theme.linkColor)
            assertEquals(colors.textPrimary, theme.listBulletColor)
            assertEquals(colors.borderSubtle, theme.tableBorderColor)
            assertEquals(colors.surfaceSunken, theme.tableHeaderBackground)
            assertEquals(colors.accentMuted.copy(alpha = 0.35f), theme.highlightColor)
            assertEquals(colors.accent, theme.taskCheckedColor)
            assertEquals(colors.borderSubtle, theme.taskUncheckedColor)
            assertEquals(colors.surfaceSunken, theme.mathBlockBackground)
            assertEquals(colors.textPrimary, theme.mathColor)
            assertEquals(colors.surfaceSunken, theme.kbdBackground)
            assertEquals(colors.surfaceRaised, theme.codeBlockTitleBackground)
        }
    }

    @Test
    fun markdownTheme_admonitionBordersReadSpecColorsAllFourCombos() {
        for (spec in specs) {
            val colors = spec.colors
            val styles = markdownTheme(spec).admonitionStyles

            assertEquals(setOf("TIP", "WARNING", "DANGER", "INFO", "NOTE"), styles.keys)
            assertEquals(colors.accent, styles.getValue("TIP").borderColor)
            assertEquals(colors.accentMuted, styles.getValue("WARNING").borderColor)
            assertEquals(colors.error, styles.getValue("DANGER").borderColor)
            assertEquals(colors.borderStrong, styles.getValue("INFO").borderColor)
            assertEquals(colors.textMuted, styles.getValue("NOTE").borderColor)
            styles.values.forEach { style ->
                assertEquals(colors.surfaceRaised, style.backgroundColor)
                assertEquals(colors.textPrimary, style.titleColor)
            }
        }
    }

    @Test
    fun darkAndLightWrappers_delegateToMarkdownTheme() {
        for (spec in specs) {
            val expected = markdownTheme(spec)
            assertEquals(expected, darkMarkdownTheme(spec))
            assertEquals(expected, lightMarkdownTheme(spec))
        }
    }
}
