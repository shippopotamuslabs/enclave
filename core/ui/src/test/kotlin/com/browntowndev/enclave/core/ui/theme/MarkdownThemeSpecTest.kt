package com.browntowndev.enclave.core.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hrm.codehigh.renderer.CodeDefaults
import com.hrm.latex.renderer.model.LatexTheme
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * ENC-422 (remapped in ENC-623): markdown colors read `spec.colors`
 * for all four family-by-mode combos via the single `markdownTheme`
 * entry point, now returning the 1.8.1 slot bundle. Code colors are
 * the documented exception: OneDarkPro in all four combos (see
 * `markdownTheme_codePaletteIsOneDarkProInAllFourCombos`).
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
    fun markdownTheme_codePaletteIsOneDarkProInAllFourCombos() {
        for (spec in specs) {
            val theme = markdownTheme(spec)

            // ENC-623 round 2: 1.2.8 rendered fenced/inline code through the
            // unconditional OneDarkProTheme default in both modes, so the
            // whole code palette (dark block + chip + light tokens) is the
            // upstream dark palette with no spec overrides, all four combos.
            assertEquals(CodeDefaults.darkColors(), theme.codeColors, "codeColors $spec")
            assertEquals(CodeDefaults.darkColors().background, theme.codeColors.background)
            assertEquals(CodeDefaults.darkColors().inlineBackground, theme.codeColors.inlineBackground)
            assertEquals(CodeDefaults.darkColors().inlineText, theme.codeColors.inlineText)
        }
    }

    @Test
    fun markdownTheme_codeTypographyAndLayoutMatchReferenceGeometryAllFourCombos() {
        for (spec in specs) {
            val theme = markdownTheme(spec)

            assertEquals(FontFamily.Monospace, theme.codeTypography.text.fontFamily)
            assertEquals(13.sp, theme.codeTypography.text.fontSize)
            assertEquals(20.sp, theme.codeTypography.text.lineHeight)
            assertEquals(FontFamily.Monospace, theme.codeTypography.inlineCode.fontFamily)
            assertEquals(13.sp, theme.codeTypography.inlineCode.fontSize)
            assertEquals(20.sp, theme.codeTypography.inlineCode.lineHeight)
            assertEquals(FontFamily.Monospace, theme.codeTypography.title.fontFamily)
            assertEquals(12.sp, theme.codeTypography.title.fontSize)
            assertEquals(FontWeight.Medium, theme.codeTypography.title.fontWeight)

            val padding = theme.codeLayout.contentPadding
            assertEquals(12.dp, padding.calculateStartPadding(LayoutDirection.Ltr))
            assertEquals(12.dp, padding.calculateEndPadding(LayoutDirection.Ltr))
            assertEquals(8.dp, padding.calculateTopPadding())
            assertEquals(8.dp, padding.calculateBottomPadding())
            assertEquals(true, theme.codeLayout.shape is RoundedCornerShape)
            assertEquals(8.dp, (theme.codeLayout.shape as RoundedCornerShape).topStart.size)
        }
    }
}