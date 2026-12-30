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
import com.mikepenz.markdown.model.DefaultMarkdownColors
import com.mikepenz.markdown.model.DefaultMarkdownTypography
import com.mikepenz.markdown.model.MarkdownColors
import com.mikepenz.markdown.model.MarkdownDimens
import com.mikepenz.markdown.model.MarkdownPadding
import com.mikepenz.markdown.model.MarkdownTypography

val LocalEnclaveTheme =
    staticCompositionLocalOf {
        TonalSpec.resolve(dark = true)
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
 * Root Enclave theme. The single Tonal spec is resolved from the dark flag
 * (ENC-1050: the theme family was deleted; only Tonal remains). Dynamic
 * color overrides the spec palette for Material slots but the spec still
 * drives shapes/elevations.
 */
@Composable
fun EnclaveTheme(
    darkTheme: Boolean? = null,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val isDarkTheme = darkTheme ?: isSystemInDarkTheme()
    val spec = EnclaveThemeSpecFactory.resolve(isDarkTheme)

    // ENC-37: non-dynamic scheme resolved from the spec by ColorSchemeResolver
    // (delegates to TonalColorScheme); the dynamic branch below still
    // overrides it when dynamicColor is enabled.
    val specScheme = ColorSchemeResolver.resolve(spec)

    // ENC-38: typography resolved from the spec bundle by TypographyResolver
    // (Gospel scale on system sans). The global Typography singleton
    // no longer participates in the theme path.
    val specTypography = TypographyResolver.resolve(spec)

    // ENC-39: shapes resolved from the spec bundle by ShapeResolver
    // (Gospel scale). The bridge previously set no shapes=, leaving
    // M3 defaults.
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

@Immutable
private data class EnclaveMarkdownPadding(
    override val block: Dp,
    override val list: Dp,
    override val listItemTop: Dp,
    override val listItemBottom: Dp,
    override val listIndent: Dp,
    override val codeBlock: PaddingValues,
    override val blockQuote: PaddingValues,
    override val blockQuoteText: PaddingValues,
    override val blockQuoteBar: PaddingValues.Absolute,
) : MarkdownPadding

@Immutable
private data class EnclaveMarkdownDimens(
    override val dividerThickness: Dp,
    override val codeBackgroundCornerSize: Dp,
    override val blockQuoteThickness: Dp,
    override val tableMaxWidth: Dp,
    override val tableCellWidth: Dp,
    override val tableCellPadding: Dp,
    override val tableCornerSize: Dp,
) : MarkdownDimens

/** OneDarkPro block background, preserved from the former code palette. */
val EnclaveCodeBlockBackground: Color = Color(0xFF282C34)

/** OneDarkPro inline-code chip background, preserved from the former code palette. */
val EnclaveInlineCodeBackground: Color = Color(0xFF30363D)

/** OneDarkPro base text color for code runs without a token color. */
val EnclaveCodeTextColor: Color = Color(0xFFABB2BF)

/**
 * The mikepenz markdown slots as one bundle (ENC-1326). The former
 * huarangmeng-only slots have no counterpart here: layout block spacing
 * maps to [MarkdownPadding.block], the code layout shape maps to
 * [MarkdownDimens.codeBackgroundCornerSize], and the LaTeX config is
 * replaced by the jlatexmath renderer in the markdown components.
 * Admonitions and the fenced-code header have no slot either; both are
 * restored as custom mikepenz components in EnclaveMarkdownComponents
 * (GitHub `[!TYPE]` blockquotes coloured from the spec, and the
 * language label plus copy button over the code background). Highlight,
 * footnote, spoiler, task, and container colors still have no slot in
 * mikepenz 0.43.0; those elements render with the text and divider
 * colors instead.
 */
@Immutable
data class EnclaveMarkdownTheme(
    val colors: MarkdownColors,
    val typography: MarkdownTypography,
    val padding: MarkdownPadding,
    val dimens: MarkdownDimens,
)

/**
 * The single markdown entry point: typography comes from [spec] and
 * every markdown color reads `spec.colors`, so markdown renders
 * on-palette in light and dark. A null [bodyStyle] falls back to the
 * spec reading style tinted with `textPrimary`.
 *
 * Slot mapping: text, paragraph, list, and table styles carry the body
 * style; headings 1-4 use `textPrimary` and headings 5-6 use
 * `textMuted`; the quote style carries `textMuted`; links use `accent`
 * with bold underline; the divider uses `borderSubtle`; the table
 * background uses `surfaceSunken`. Code surfaces keep the OneDarkPro
 * exception in both modes: block background `#282C34`, inline chip
 * `#30363D`, fixed 13sp/20sp monospace, code padding 12dp horizontal
 * and 8dp vertical, and an 8dp corner. Block spacing stays 18dp.
 */
fun markdownTheme(
    spec: EnclaveThemeSpec,
    bodyStyle: TextStyle? = null,
): EnclaveMarkdownTheme {
    val colors = spec.colors
    val typography = TypographyResolver.resolve(spec)
    val headings = headingStyles(spec, typography, colors.textPrimary, colors.textMuted)
    val body =
        bodyStyle ?: spec.typography.readingTextStyle.copy(color = colors.textPrimary)
    return EnclaveMarkdownTheme(
        colors = markdownColors(colors),
        typography = markdownTypography(colors, headings, body),
        padding = markdownPadding(),
        dimens = markdownDimens(),
    )
}

private fun markdownColors(colors: EnclaveColors): MarkdownColors =
    DefaultMarkdownColors(
        text = colors.textPrimary,
        codeBackground = EnclaveCodeBlockBackground,
        inlineCodeBackground = EnclaveInlineCodeBackground,
        dividerColor = colors.borderSubtle,
        tableBackground = colors.surfaceSunken,
    )

private fun markdownTypography(
    colors: EnclaveColors,
    headings: List<TextStyle>,
    body: TextStyle,
): MarkdownTypography {
    val codeStyle =
        TextStyle(
            color = EnclaveCodeTextColor,
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
            lineHeight = 20.sp,
        )
    return DefaultMarkdownTypography(
        h1 = headings[0],
        h2 = headings[1],
        h3 = headings[2],
        h4 = headings[3],
        h5 = headings[4],
        h6 = headings[5],
        text = body,
        code = codeStyle,
        inlineCode = codeStyle,
        quote = body.copy(color = colors.textMuted),
        paragraph = body,
        ordered = body,
        bullet = body,
        list = body,
        textLink =
            androidx.compose.ui.text.TextLinkStyles(
                style =
                    androidx.compose.ui.text.SpanStyle(
                        color = colors.accent,
                        fontWeight = FontWeight.Bold,
                        textDecoration = TextDecoration.Underline,
                    ),
            ),
        table = body,
    )
}

private fun markdownPadding(): MarkdownPadding =
    EnclaveMarkdownPadding(
        block = 18.dp,
        list = 4.dp,
        listItemTop = 4.dp,
        listItemBottom = 4.dp,
        listIndent = 8.dp,
        codeBlock = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        blockQuote = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
        blockQuoteText = PaddingValues(vertical = 4.dp),
        blockQuoteBar =
            PaddingValues.Absolute(left = 4.dp, top = 2.dp, right = 4.dp, bottom = 2.dp),
    )

private fun markdownDimens(): MarkdownDimens =
    EnclaveMarkdownDimens(
        dividerThickness = 1.dp,
        codeBackgroundCornerSize = 8.dp,
        blockQuoteThickness = 2.dp,
        tableMaxWidth = Dp.Unspecified,
        tableCellWidth = 160.dp,
        tableCellPadding = 16.dp,
        tableCornerSize = 8.dp,
    )
