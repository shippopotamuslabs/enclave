package com.browntowndev.enclave.core.ui.theme

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hrm.codehigh.renderer.CodeDefaults
import com.hrm.latex.renderer.model.LatexTheme
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * ENC-422 (remapped in ENC-623): every markdown color reads `spec.colors`
 * for all four family-by-mode combos via the single `markdownTheme`
 * entry point, now returning the 1.8.1 slot bundle.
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
            assertEquals(colors.textPrimary, mdColors.heading)
            assertEquals(colors.textPrimary, theme.typography.text.color)
            assertEquals(colors.textPrimary, mdColors.text)
            assertEquals(colors.textPrimary, theme.codeColors.inlineText)
            assertEquals(colors.textPrimary, theme.codeTypography.inlineCode.color)
            assertEquals(FontFamily.Monospace, theme.codeTypography.inlineCode.fontFamily)
            assertEquals(colors.surfaceSunken, theme.codeColors.inlineBackground)
            assertEquals(colors.borderSubtle, theme.codeColors.inlineBorder)
            assertEquals(colors.textPrimary, theme.codeColors.text)
            assertEquals(colors.textPrimary, theme.codeTypography.text.color)
            assertEquals(FontFamily.Monospace, theme.codeTypography.text.fontFamily)
            assertEquals(colors.surfaceSunken, theme.codeColors.background)
            assertEquals(18.dp, theme.layout.blockSpacing)
            assertEquals(colors.borderSubtle, mdColors.blockQuoteBorder)
            assertEquals(colors.textMuted, mdColors.blockQuoteText)
            assertEquals(colors.borderSubtle, mdColors.divider)
            assertEquals(colors.accent, mdColors.link)
            assertEquals(colors.textPrimary, mdColors.listBullet)
            assertEquals(colors.borderSubtle, mdColors.tableBorder)
            assertEquals(colors.surfaceSunken, mdColors.tableHeaderBackground)
            assertEquals(colors.accentMuted.copy(alpha = 0.35f), mdColors.highlight)
            assertEquals(colors.accent, mdColors.taskChecked)
            assertEquals(colors.borderSubtle, mdColors.taskUnchecked)
            assertEquals(colors.textPrimary, mdColors.footnote)
            assertEquals(colors.surfaceSunken, mdColors.kbdBackground)
            assertEquals(colors.textMuted, mdColors.spoiler)
            assertEquals(colors.surfaceSunken, mdColors.containerBackground)
            assertEquals(colors.surfaceRaised, mdColors.containerHeaderBackground)
            assertEquals(19.2.sp, theme.latexConfig.fontSize)
            assertEquals(
                LatexTheme.light(color = colors.textPrimary, backgroundColor = colors.surfaceSunken),
                theme.latexConfig.theme,
            )
        }
    }

    @Test
    fun markdownTheme_admonitionBordersReadSpecColorsAllFourCombos() {
        for (spec in specs) {
            val colors = spec.colors
            val theme = markdownTheme(spec)
            val styles = theme.colors.admonitions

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
            assertEquals(
                mapOf(
                    "TIP" to "✨",
                    "WARNING" to "⚠️",
                    "DANGER" to "❌",
                    "INFO" to "ℹ️",
                    "NOTE" to "📝",
                ),
                theme.components.admonitionIcons,
            )
        }
    }

    @Test
    fun markdownTheme_codeSyntaxPaletteMatchesSpecModeAllFourCombos() {
        for (spec in specs) {
            val theme = markdownTheme(spec)
            val base =
                if (spec.dark) CodeDefaults.darkColors() else CodeDefaults.lightColors()

            assertEquals(base.keyword, theme.codeColors.keyword, "keyword $spec")
            assertEquals(base.string, theme.codeColors.string, "string $spec")
            assertEquals(base.comment, theme.codeColors.comment, "comment $spec")
            assertEquals(base.function, theme.codeColors.function, "function $spec")
        }
    }
}