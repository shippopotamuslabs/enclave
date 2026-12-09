package com.browntowndev.enclave.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hrm.markdown.renderer.AdmonitionStyle
import com.hrm.markdown.renderer.MarkdownTheme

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

private fun admonitionStyles(colors: EnclaveColors): Map<String, AdmonitionStyle> =
    mapOf(
        "TIP" to
            AdmonitionStyle(
                borderColor = colors.accent,
                backgroundColor = colors.surfaceRaised,
                iconText = "✨",
                titleColor = colors.textPrimary,
            ),
        "WARNING" to
            AdmonitionStyle(
                borderColor = colors.accentMuted,
                backgroundColor = colors.surfaceRaised,
                iconText = "⚠️",
                titleColor = colors.textPrimary,
            ),
        "DANGER" to
            AdmonitionStyle(
                borderColor = colors.error,
                backgroundColor = colors.surfaceRaised,
                iconText = "❌",
                titleColor = colors.textPrimary,
            ),
        "INFO" to
            AdmonitionStyle(
                borderColor = colors.borderStrong,
                backgroundColor = colors.surfaceRaised,
                iconText = "ℹ️",
                titleColor = colors.textPrimary,
            ),
        "NOTE" to
            AdmonitionStyle(
                borderColor = colors.textMuted,
                backgroundColor = colors.surfaceRaised,
                iconText = "📝",
                titleColor = colors.textPrimary,
            ),
    )

/**
 * The single markdown entry point (ENC-422): typography comes from [spec]
 * (ENC-38) and every color reads `spec.colors`, so both families render
 * on-palette in light and dark with no mode branching. A null [bodyStyle]
 * falls back to the spec reading style tinted with `textPrimary`.
 *
 * Slot to role: headings 1-4/body/inline+code text/math text ->
 * `textPrimary`; headings 5-6/blockquote text -> `textMuted`; links and
 * task-checked -> `accent`; inset surfaces (inline code, code block, math,
 * kbd, table header) -> `surfaceSunken`; borders/divider/task-unchecked ->
 * `borderSubtle`; code title strip and admonition background ->
 * `surfaceRaised` (separates the title strip from the sunken code body).
 * Highlight is `accentMuted` at 35% over the page surface: opaque
 * `accentMuted` behind `textPrimary` text is only about 3.0-3.5:1 under
 * Neo, while the translucent wash stays above 8:1 in all four
 * family-by-mode combos. Admonition borders: tip `accent`, warning
 * `accentMuted`, danger `error` (identical to the former Neo constants);
 * info `borderStrong` and note `textMuted` replace the former hex
 * literals, which had no spec counterpart. Keys are uppercase: the
 * renderer uppercases the parsed type before its map lookup, so the
 * former lowercase keys never matched and admonitions were dropped.
 */
fun markdownTheme(
    spec: EnclaveThemeSpec,
    bodyStyle: TextStyle? = null,
): MarkdownTheme {
    val colors = spec.colors
    val typography = TypographyResolver.resolve(spec)
    return MarkdownTheme(
        headingStyles = headingStyles(spec, typography, colors.textPrimary, colors.textMuted),
        bodyStyle = bodyStyle ?: spec.typography.readingTextStyle.copy(color = colors.textPrimary),
        inlineCodeStyle = SpanStyle(color = colors.textPrimary),
        inlineCodeBackground = colors.surfaceSunken,
        codeBlockStyle =
            typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                color = colors.textPrimary,
            ),
        codeBlockBackground = colors.surfaceSunken,
        blockSpacing = 18.dp,
        blockQuoteBorderColor = colors.borderSubtle,
        blockQuoteTextColor = colors.textMuted,
        dividerColor = colors.borderSubtle,
        linkColor = colors.accent,
        listBulletColor = colors.textPrimary,
        tableBorderColor = colors.borderSubtle,
        tableHeaderBackground = colors.surfaceSunken,
        highlightColor = colors.accentMuted.copy(alpha = 0.35f),
        taskCheckedColor = colors.accent,
        taskUncheckedColor = colors.borderSubtle,
        mathBlockBackground = colors.surfaceSunken,
        mathColor = colors.textPrimary,
        admonitionStyles = admonitionStyles(colors),
        kbdBackground = colors.surfaceSunken,
        codeBlockTitleBackground = colors.surfaceRaised,
    )
}

/** Dark-mode delegating wrapper kept for existing callers/tests (ENC-422). */
fun darkMarkdownTheme(
    spec: EnclaveThemeSpec,
    bodyStyle: TextStyle? = null,
): MarkdownTheme = markdownTheme(spec, bodyStyle)

/** Light-mode delegating wrapper kept for existing callers/tests (ENC-422). */
fun lightMarkdownTheme(
    spec: EnclaveThemeSpec,
    bodyStyle: TextStyle? = null,
): MarkdownTheme = markdownTheme(spec, bodyStyle)
