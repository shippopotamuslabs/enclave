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

private fun darkAdmonitionStyles(): Map<String, AdmonitionStyle> =
    mapOf(
        "tip" to
            AdmonitionStyle(
                borderColor = PeachAccent,
                backgroundColor = DarkSurface,
                iconText = "\u2728",
                titleColor = DarkOnBackground,
            ),
        "warning" to
            AdmonitionStyle(
                borderColor = PeachVariant,
                backgroundColor = DarkSurface,
                iconText = "\u26A0\uFE0F",
                titleColor = DarkOnBackground,
            ),
        "danger" to
            AdmonitionStyle(
                borderColor = ErrorRed,
                backgroundColor = DarkSurface,
                iconText = "\u274C",
                titleColor = DarkOnBackground,
            ),
        "info" to
            AdmonitionStyle(
                borderColor = Color(0xFF3182CE),
                backgroundColor = DarkSurface,
                iconText = "\u2139\uFE0F",
                titleColor = DarkOnBackground,
            ),
        "note" to
            AdmonitionStyle(
                borderColor = Color(0xFF805AD5),
                backgroundColor = DarkSurface,
                iconText = "\uD83D\uDCDD",
                titleColor = DarkOnBackground,
            ),
    )

/**
 * The single dark markdown entry point (ENC-38, Chomp round 1): heading and
 * body styles read typography from [spec]; a null [bodyStyle] falls back to
 * the spec reading style tinted with the dark on-background color. The
 * Material typography is resolved once and threaded through headings and
 * code blocks. Colors remain the dark markdown palette.
 */
fun darkMarkdownTheme(
    spec: EnclaveThemeSpec,
    bodyStyle: TextStyle? = null,
): MarkdownTheme {
    val typography = TypographyResolver.resolve(spec)
    return MarkdownTheme(
        headingStyles = headingStyles(spec, typography, DarkOnBackground, DarkOnSurfaceVariant),
        bodyStyle = bodyStyle ?: spec.typography.readingTextStyle.copy(color = DarkOnBackground),
        inlineCodeStyle = SpanStyle(color = DarkOnBackground),
        inlineCodeBackground = DarkSurfaceVariant,
        codeBlockStyle =
            typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                color = DarkOnBackground,
            ),
        codeBlockBackground = DarkSurface,
        blockSpacing = 18.dp,
        blockQuoteBorderColor = DarkOutline,
        blockQuoteTextColor = DarkOnSurfaceVariant,
        dividerColor = DarkOutline,
        linkColor = PeachAccent,
        listBulletColor = DarkOnBackground,
        tableBorderColor = DarkOutline,
        tableHeaderBackground = DarkSurface,
        highlightColor = Color(0xFF5C4B00),
        taskCheckedColor = Color(0xFF3FB950),
        taskUncheckedColor = DarkOutline,
        mathBlockBackground = DarkSurface,
        mathColor = DarkOnBackground,
        admonitionStyles = darkAdmonitionStyles(),
        kbdBackground = DarkSurfaceVariant,
        codeBlockTitleBackground = Color(0xFF21262D),
    )
}

private fun lightAdmonitionStyles(): Map<String, AdmonitionStyle> =
    mapOf(
        "tip" to
            AdmonitionStyle(
                borderColor = PurpleLightPrimary,
                backgroundColor = LightSurface,
                iconText = "\u2728",
                titleColor = LightOnBackground,
            ),
        "warning" to
            AdmonitionStyle(
                borderColor = GoldVariant,
                backgroundColor = LightSurface,
                iconText = "\u26A0\uFE0F",
                titleColor = LightOnBackground,
            ),
        "danger" to
            AdmonitionStyle(
                borderColor = ErrorRed,
                backgroundColor = LightSurface,
                iconText = "\u274C",
                titleColor = LightOnBackground,
            ),
        "info" to
            AdmonitionStyle(
                borderColor = Color(0xFF3182CE),
                backgroundColor = LightSurface,
                iconText = "\u2139\uFE0F",
                titleColor = LightOnBackground,
            ),
        "note" to
            AdmonitionStyle(
                borderColor = Color(0xFF805AD5),
                backgroundColor = LightSurface,
                iconText = "\uD83D\uDCDD",
                titleColor = LightOnBackground,
            ),
    )

/**
 * The single light markdown entry point (ENC-38, Chomp round 1): see
 * [darkMarkdownTheme]; a null [bodyStyle] falls back to the spec reading
 * style tinted with the light on-background color.
 */
fun lightMarkdownTheme(
    spec: EnclaveThemeSpec,
    bodyStyle: TextStyle? = null,
): MarkdownTheme {
    val typography = TypographyResolver.resolve(spec)
    return MarkdownTheme(
        headingStyles = headingStyles(spec, typography, LightOnBackground, Color(0xFF475569)),
        bodyStyle = bodyStyle ?: spec.typography.readingTextStyle.copy(color = LightOnBackground),
        inlineCodeStyle = SpanStyle(color = LightOnBackground),
        inlineCodeBackground = LightSurface,
        codeBlockStyle =
            typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                color = LightOnBackground,
            ),
        codeBlockBackground = LightSurface,
        blockSpacing = 18.dp,
        blockQuoteBorderColor = LightOutline,
        blockQuoteTextColor = Color(0xFF475569),
        dividerColor = LightOutline,
        linkColor = PurpleLightPrimary,
        listBulletColor = LightOnBackground,
        tableBorderColor = LightOutline,
        tableHeaderBackground = LightSurface,
        highlightColor = Color(0xFFFEF08A), // Light yellow highlight
        taskCheckedColor = Color(0xFF16A34A),
        taskUncheckedColor = LightOutline,
        mathBlockBackground = LightSurface,
        mathColor = LightOnBackground,
        admonitionStyles = lightAdmonitionStyles(),
        kbdBackground = LightSurface,
        codeBlockTitleBackground = Color(0xFFE2E8F0),
    )
}
