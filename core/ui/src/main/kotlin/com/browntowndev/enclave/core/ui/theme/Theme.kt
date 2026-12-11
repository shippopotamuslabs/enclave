package com.browntowndev.enclave.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hrm.codehigh.renderer.CodeColors
import com.hrm.codehigh.renderer.CodeDefaults
import com.hrm.codehigh.renderer.CodeLayout
import com.hrm.codehigh.renderer.CodeTypography
import com.hrm.latex.renderer.model.LatexConfig
import com.hrm.latex.renderer.model.LatexTheme
import com.hrm.markdown.renderer.MarkdownAdmonitionColors
import com.hrm.markdown.renderer.MarkdownColors
import com.hrm.markdown.renderer.MarkdownComponents
import com.hrm.markdown.renderer.MarkdownLayout
import com.hrm.markdown.renderer.MarkdownTypography

val LocalEnclaveTheme =
    staticCompositionLocalOf {
        NeoBrutalistSpec.resolve(dark = true)
    }

object EnclaveThemeAccessor {
    val colors: EnclaveColors
        @Composable get() = LocalEnclaveTheme.current.colors

    val shapes: EnclaveShapes
        @Composable get() = LocalEnclaveTheme.current.shapes

    val elevations: EnclaveElevations
        @Composable get() = LocalEnclaveTheme.current.elevations

    val glass: EnclaveGlass
        @Composable get() = LocalEnclaveTheme.current.glass

    val surfacePolicy: EnclaveSurfacePolicy
        @Composable get() = LocalEnclaveTheme.current.surfacePolicy

    val screenHorizontalPadding: Dp
        @Composable get() = LocalEnclaveTheme.current.screenHorizontalPadding

    val iconTileSize: Dp
        @Composable get() = LocalEnclaveTheme.current.iconTileSize

    val spec: EnclaveThemeSpec
        @Composable get() = LocalEnclaveTheme.current
}

/**
 * Root Enclave theme. [themeFamily] selects the spec (ENC-1, UI_DESIGN_SPEC §1.4);
 * the default preserves the historical neo-brutalist rendering until ENC-7/ENC-9
 * wire persisted preferences. Dynamic color overrides the spec palette for
 * Material slots but the spec still drives shapes/elevations.
 */
@Composable
fun EnclaveTheme(
    darkTheme: Boolean? = null,
    dynamicColor: Boolean = false,
    themeFamily: EnclaveThemeId = EnclaveThemeId.NeoBrutalist,
    content: @Composable () -> Unit,
) {
    val isDarkTheme = darkTheme ?: isSystemInDarkTheme()
    val spec = EnclaveThemeSpecFactory.resolve(themeFamily, isDarkTheme)

    // ENC-37: non-dynamic scheme resolved from the spec by ColorSchemeResolver
    // (Tonal delegates to TonalColorScheme; Neo mapping verbatim); the dynamic
    // branch below still overrides it when dynamicColor is enabled.
    val specScheme = ColorSchemeResolver.resolve(spec)

    // ENC-38: typography resolved from the spec bundle by TypographyResolver
    // (Neo: former Type.kt singleton values verbatim on IBM Plex Sans;
    // Tonal: Gospel scale on system sans). The global Typography singleton
    // no longer participates in the theme path.
    val specTypography = TypographyResolver.resolve(spec)

    // ENC-39: shapes resolved from the spec bundle by ShapeResolver (Tonal:
    // Gospel scale; Neo: unified cornerRadius). The bridge previously set no
    // shapes=, leaving M3 defaults for both families.
    val specShapes = ShapeResolver.resolve(spec)

    val colorScheme =
        when {
            dynamicColor -> {
                val context = LocalContext.current
                if (isDarkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }
            else -> specScheme
        }

    CompositionLocalProvider(LocalEnclaveTheme provides spec) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = specTypography,
            shapes = specShapes,
            content = content,
        )
    }
}

/**
 * Shared markdown heading builder (Chomp round 1): the six heading styles
 * differ between dark and light only in [primary] (headings 1–4) and
 * [secondary] (headings 5–6) colors; sizes come from the spec-derived
 * [typography] resolved once by the caller.
 */
private fun headingStyles(
    spec: EnclaveThemeSpec,
    typography: Typography,
    primary: Color,
    secondary: Color,
): List<TextStyle> =
    listOf(
        spec.typography.readingTextStyle.copy(
            color = primary,
            fontWeight = FontWeight.ExtraBold,
            fontSize = typography.headlineLarge.fontSize,
            lineHeight = typography.headlineLarge.lineHeight,
            textDecoration = TextDecoration.None,
        ),
        spec.typography.readingTextStyle.copy(
            color = primary,
            fontWeight = FontWeight.ExtraBold,
            fontSize = typography.headlineMedium.fontSize,
            lineHeight = typography.headlineMedium.lineHeight,
            textDecoration = TextDecoration.None,
        ),
        spec.typography.readingTextStyle.copy(
            color = primary,
            fontWeight = FontWeight.Bold,
            fontSize = typography.titleLarge.fontSize,
            lineHeight = typography.titleLarge.lineHeight,
            textDecoration = TextDecoration.None,
        ),
        spec.typography.readingTextStyle.copy(
            color = primary,
            fontWeight = FontWeight.Bold,
            fontSize = typography.titleMedium.fontSize,
            lineHeight = typography.titleMedium.lineHeight,
            textDecoration = TextDecoration.None,
        ),
        spec.typography.readingTextStyle.copy(
            color = secondary,
            fontWeight = FontWeight.Bold,
            fontSize = typography.titleMedium.fontSize,
            lineHeight = typography.titleMedium.lineHeight,
            textDecoration = TextDecoration.None,
        ),
        spec.typography.readingTextStyle.copy(
            color = secondary,
            fontWeight = FontWeight.Bold,
            fontSize = typography.titleMedium.fontSize,
            lineHeight = typography.titleMedium.lineHeight,
            textDecoration = TextDecoration.None,
        ),
    )

private fun admonitionColors(colors: EnclaveColors): Map<String, MarkdownAdmonitionColors> =
    mapOf(
        "TIP" to
            MarkdownAdmonitionColors(
                borderColor = colors.accent,
                backgroundColor = colors.surfaceRaised,
                titleColor = colors.textPrimary,
            ),
        "WARNING" to
            MarkdownAdmonitionColors(
                borderColor = colors.accentMuted,
                backgroundColor = colors.surfaceRaised,
                titleColor = colors.textPrimary,
            ),
        "DANGER" to
            MarkdownAdmonitionColors(
                borderColor = colors.error,
                backgroundColor = colors.surfaceRaised,
                titleColor = colors.textPrimary,
            ),
        "INFO" to
            MarkdownAdmonitionColors(
                borderColor = colors.borderStrong,
                backgroundColor = colors.surfaceRaised,
                titleColor = colors.textPrimary,
            ),
        "NOTE" to
            MarkdownAdmonitionColors(
                borderColor = colors.textMuted,
                backgroundColor = colors.surfaceRaised,
                titleColor = colors.textPrimary,
            ),
    )

/**
 * ENC-623 admonition icons, preserved verbatim from the 1.2.8
 * AdmonitionStyle.iconText values. Renderer 1.8.1 dropped iconText
 * from the colors slot but renders the same title-row emoji from
 * MarkdownComponents.admonitionIcons (falling back to "ℹ️"), so the
 * 1.2.8 visuals survive with no admonition redesign -- this map is the
 * only place the icons now live.
 */
private fun admonitionIcons(): Map<String, String> =
    mapOf(
        "TIP" to "✨",
        "WARNING" to "⚠️",
        "DANGER" to "❌",
        "INFO" to "ℹ️",
        "NOTE" to "📝",
    )

/**
 * The 1.8.1 markdown slots (ENC-623) as one bundle: Markdown() now takes
 * colors/typography/layout plus separate code-block
 * colors/typography/layout, a LaTeX config and components, so the
 * ENC-422 single entry point returns them together instead of the
 * removed MarkdownTheme. Callers pass each field to the matching
 * Markdown() parameter.
 */
@Immutable
data class EnclaveMarkdownTheme(
    val colors: MarkdownColors,
    val typography: MarkdownTypography,
    val layout: MarkdownLayout,
    val codeColors: CodeColors,
    val codeTypography: CodeTypography,
    val codeLayout: CodeLayout,
    val latexConfig: LatexConfig,
    val components: MarkdownComponents,
)

/**
 * The single markdown entry point (ENC-422, remapped in ENC-623):
 * typography comes from [spec] (ENC-38) and every markdown color reads
 * `spec.colors`, so both families render on-palette in light and dark.
 * A null [bodyStyle] falls back to the spec reading style tinted with
 * `textPrimary`. Code surfaces are the one deliberate exception (see
 * the ENC-623 code-surface note below).
 *
 * Slot to role (1.2.8 MarkdownTheme slot -> 1.8.1 slot): headings 1-4
 * (headingStyles[0..3] -> typography h1-h4, colors.heading) and body
 * (bodyStyle -> typography.text, colors.text) -> `textPrimary`;
 * headings 5-6 -> `textMuted`; blockquote text -> `textMuted`; math
 * text (mathColor -> latexConfig theme color) -> `textPrimary`; links
 * and task-checked -> `accent`; inset surfaces (math block ->
 * latexConfig theme background, kbdBackground, tableHeaderBackground,
 * and codeBlockBackground in its container role ->
 * colors.containerBackground) -> `surfaceSunken`; borders
 * (blockQuoteBorder, divider, tableBorder, taskUnchecked) ->
 * `borderSubtle`; admonition background -> `surfaceRaised`. The 1.2.8
 * codeBlockTitleBackground only ever painted the tab-block header
 * strip (the fenced-code header had no such slot), so it lands on
 * colors.containerHeaderBackground -> `surfaceRaised`; the 1.8.1
 * fenced-code toolbar is transparent over codeColors.background.
 * Highlight is `accentMuted` at 35% over the page surface: opaque
 * `accentMuted` behind `textPrimary` text is only about 3.0-3.5:1
 * under Neo, while the translucent wash stays above 8:1 in all four
 * family-by-mode combos. Admonition borders: tip `accent`, warning
 * `accentMuted`, danger `error` (identical to the former Neo
 * constants); info `borderStrong` and note `textMuted` replace the
 * former hex literals, which had no spec counterpart. Keys are
 * uppercase: the renderer uppercases the parsed type before its map
 * lookup, so the former lowercase keys never matched and admonitions
 * were dropped.
 *
 * ENC-623 admonition decision: icons are preserved, not dropped.
 * MarkdownAdmonitionColors has no iconText, but MarkdownComponents.
 * admonitionIcons renders the same title-row emoji (see
 * admonitionIcons), so no admonition visual redesign was needed.
 * Types the bundle does not list (CAUTION, IMPORTANT) fall back to
 * NOTE colors/icons, exactly as in 1.2.8.
 *
 * ENC-623 code-surface note (round 2, from the 1.2.8 goldens and
 * sources): fenced and inline code render on the upstream OneDarkPro
 * palette in BOTH modes and families -- dark block, dark inline chip,
 * light tokens -- via CodeDefaults.darkColors() with no spec
 * overrides, fixed 13sp/20sp Monospace typography (title 12sp
 * Medium), and CodeLayout horizontal 12.dp / vertical 8.dp with an
 * 8.dp rounded shape. That replicates what 1.2.8 actually rendered:
 * its LocalCodeTheme defaulted unconditionally to OneDarkProTheme,
 * this entry point never passed a code theme, and its production
 * paths ignored the MarkdownTheme code slots above (fenced code
 * painted through the codehigh CodeTheme; inline code through
 * InlineCodeDefaults with a fixed 13sp/20sp style on a dark chip --
 * the MarkdownTheme inline/code slots were only null-measurer
 * fallbacks). The 1.8.1 OneDarkProColors carry identical token
 * hexes to OneDarkProTheme, and the layout matches the old codehigh
 * geometry (vertical 8.dp around lines, horizontal 12.dp per line)
 * plus the old markdown clip radius default (8.dp, never overridden
 * here). Typography colors are left unspecified on purpose: the 1.8.1
 * painters apply CodeColors per token / as inlineText, and a
 * typography color would win the merge over inlineText.
 *
 * Slots with no ENC-422 counterpart: footnote reads `textPrimary`
 * (the 1.2.8 footnoteStyle carried no color over the body style);
 * spoiler reads `textMuted`, the nearest muted role for the obscuring
 * bar (ENC-422 never themed spoiler). Math has no block-background
 * slot in 1.8.1 (the block paints no background box), so
 * surfaceSunken rides on the LaTeX theme background; the 19.2.sp
 * size preserves the 1.2.8 effective size (default mathFontSize 16,
 * scaled by 1.2).
 *
 * Known 1.8.1 limits (no theming slot exists): tables always stretch
 * to the viewport width (AutoTableViewport pins a viewport minimum
 * width and the auto column algorithm distributes the extra equally;
 * MarkdownLayout.tableCellPadding is the only table geometry slot),
 * and the task-checkbox marker gap is the internal
 * TaskListMarkerGap (8.dp) with no public slot (listIndent shifts
 * the whole row, not the checkbox-to-label gap). Neither table nor
 * list rendering is replaceable through MarkdownRenderKeys.
 */
fun markdownTheme(
    spec: EnclaveThemeSpec,
    bodyStyle: TextStyle? = null,
): EnclaveMarkdownTheme {
    val colors = spec.colors
    val typography = TypographyResolver.resolve(spec)
    val headings = headingStyles(spec, typography, colors.textPrimary, colors.textMuted)
    return EnclaveMarkdownTheme(
        colors =
            MarkdownColors(
                text = colors.textPrimary,
                heading = colors.textPrimary,
                link = colors.accent,
                blockQuoteBorder = colors.borderSubtle,
                blockQuoteText = colors.textMuted,
                divider = colors.borderSubtle,
                listBullet = colors.textPrimary,
                tableBorder = colors.borderSubtle,
                tableHeaderBackground = colors.surfaceSunken,
                highlight = colors.accentMuted.copy(alpha = 0.35f),
                taskChecked = colors.accent,
                taskUnchecked = colors.borderSubtle,
                footnote = colors.textPrimary,
                kbdBackground = colors.surfaceSunken,
                spoiler = colors.textMuted,
                containerBackground = colors.surfaceSunken,
                containerHeaderBackground = colors.surfaceRaised,
                admonitions = admonitionColors(colors),
            ),
        typography =
            MarkdownTypography(
                h1 = headings[0],
                h2 = headings[1],
                h3 = headings[2],
                h4 = headings[3],
                h5 = headings[4],
                h6 = headings[5],
                text = bodyStyle ?: spec.typography.readingTextStyle.copy(color = colors.textPrimary),
            ),
        layout = MarkdownLayout(blockSpacing = 18.dp),
        codeColors = CodeDefaults.darkColors(),
        codeTypography =
            CodeTypography(
                text =
                    TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                    ),
                inlineCode =
                    TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                    ),
                title =
                    TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
            ),
        codeLayout =
            CodeLayout(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                shape = RoundedCornerShape(8.dp),
            ),
        latexConfig =
            LatexConfig(
                fontSize = 19.2.sp,
                theme =
                    LatexTheme.light(
                        color = colors.textPrimary,
                        backgroundColor = colors.surfaceSunken,
                    ),
            ),
        components = MarkdownComponents(admonitionIcons = admonitionIcons()),
    )
}
