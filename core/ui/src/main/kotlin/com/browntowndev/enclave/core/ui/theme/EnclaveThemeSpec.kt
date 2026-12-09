package com.browntowndev.enclave.core.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class EnclaveColors(
    val accent: Color,
    val onAccent: Color,
    val accentMuted: Color,
    val surfaceBase: Color,
    val surfaceRaised: Color,
    val surfaceSunken: Color,
    val borderStrong: Color,
    val borderSubtle: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val error: Color,
    val onError: Color,
)

@Immutable
data class EnclaveShapes(
    val panel: Shape,
    val panelCorner: Dp,
    val button: Shape,
    val chip: Shape,
    val chipCorner: Dp,
    val borderWidth: Dp,
)

@Immutable
data class EnclaveElevations(
    val cardShadowOffset: Dp,
    val buttonShadowOffset: Dp,
    val useHardShadow: Boolean,
    val hardShadowColor: Color,
)

/**
 * Translucent blur-over-content treatment for bars floating over scrolling media.
 * Disabled specs render those bars solid/opaque instead.
 */
@Immutable
data class EnclaveGlass(
    val enabled: Boolean,
    val tint: Color,
    val blurRadius: Dp,
    val noiseFactor: Float,
)

/**
 * Family-shared scale parameters for one text role (ENC-38): size, leading,
 * weight, and letter spacing. The font family is not stored per role — the
 * bridge applies the spec's [EnclaveTypography.uiFontFamily] to every role.
 */
@Immutable
data class EnclaveTextStyleSpec(
    val fontSize: TextUnit,
    val lineHeight: TextUnit,
    val fontWeight: FontWeight,
    val letterSpacing: TextUnit,
)

/**
 * The twelve M3 text roles both families define (ENC-38). Display roles are
 * Material-family only: Neo leaves them at the Material defaults (as the
 * former global `Typography` singleton did), and the Tonal bridge takes them
 * from Gospel `ShippopotamusTypography` (see `TypographyResolver`).
 */
@Immutable
data class EnclaveTypeScale(
    val headlineLarge: EnclaveTextStyleSpec,
    val headlineMedium: EnclaveTextStyleSpec,
    val headlineSmall: EnclaveTextStyleSpec,
    val titleLarge: EnclaveTextStyleSpec,
    val titleMedium: EnclaveTextStyleSpec,
    val titleSmall: EnclaveTextStyleSpec,
    val bodyLarge: EnclaveTextStyleSpec,
    val bodyMedium: EnclaveTextStyleSpec,
    val bodySmall: EnclaveTextStyleSpec,
    val labelLarge: EnclaveTextStyleSpec,
    val labelMedium: EnclaveTextStyleSpec,
    val labelSmall: EnclaveTextStyleSpec,
)

/**
 * Typography bundle carried by the spec (ENC-38): UI + reading font
 * families, the long-form reading style built from the reading family, and
 * the family type scale. The complete M3 `Typography` is derived from this
 * bundle at the `Theme.kt` bridge (`TypographyResolver`), mirroring
 * `ColorSchemeResolver` for colors (ENC-37).
 */
@Immutable
data class EnclaveTypography(
    val uiFontFamily: FontFamily,
    val readingFontFamily: FontFamily,
    val readingTextStyle: TextStyle,
    val scale: EnclaveTypeScale,
)

@Immutable
data class EnclaveThemeSpec(
    val id: EnclaveThemeId,
    val dark: Boolean,
    val colors: EnclaveColors,
    val shapes: EnclaveShapes,
    val elevations: EnclaveElevations,
    val glass: EnclaveGlass,
    val typography: EnclaveTypography,
)

internal fun tonalGlass(dark: Boolean): EnclaveGlass =
    EnclaveGlass(
        enabled = true,
        tint = if (dark) Color.Black.copy(alpha = 0.4f) else Color.White.copy(alpha = 0.55f),
        blurRadius = 24.dp,
        noiseFactor = 0.15f,
    )

internal fun opaqueGlass(): EnclaveGlass =
    EnclaveGlass(
        enabled = false,
        tint = Color.Transparent,
        blurRadius = 0.dp,
        noiseFactor = 0f,
    )

internal fun tonalShapes(): EnclaveShapes =
    EnclaveShapes(
        panel = RoundedCornerShape(ShippopotamusShapeScale.medium),
        panelCorner = ShippopotamusShapeScale.medium,
        button = RoundedCornerShape(ShippopotamusShapeScale.medium),
        chip = RoundedCornerShape(ShippopotamusShapeScale.small),
        chipCorner = ShippopotamusShapeScale.small,
        borderWidth = 1.dp,
    )

internal fun neoBrutalistShapes(): EnclaveShapes =
    EnclaveShapes(
        panel = RoundedCornerShape(EnclaveNeoTokens.cornerRadius),
        panelCorner = EnclaveNeoTokens.cornerRadius,
        button = RoundedCornerShape(EnclaveNeoTokens.cornerRadius),
        chip = RoundedCornerShape(EnclaveNeoTokens.cornerRadius),
        chipCorner = EnclaveNeoTokens.cornerRadius,
        borderWidth = EnclaveNeoTokens.borderWidth,
    )

/** Long-form reading style (16sp/26sp, Normal) on [readingFontFamily]; shared by both families. */
private fun readingTextStyle(readingFontFamily: FontFamily): TextStyle =
    TextStyle(
        fontFamily = readingFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 26.sp,
        letterSpacing = 0.sp,
    )

private fun typeStyleSpec(
    size: Int,
    lineHeight: Int,
    weight: FontWeight,
): EnclaveTextStyleSpec =
    EnclaveTextStyleSpec(
        fontSize = size.sp,
        lineHeight = lineHeight.sp,
        fontWeight = weight,
        letterSpacing = 0.sp,
    )

private fun styleSpecFrom(style: TextStyle): EnclaveTextStyleSpec =
    EnclaveTextStyleSpec(
        fontSize = style.fontSize,
        lineHeight = style.lineHeight,
        fontWeight = style.fontWeight ?: FontWeight.Normal,
        letterSpacing = style.letterSpacing,
    )

/**
 * Neo typography (ENC-38): IBM Plex Sans UI + Source Serif 4 reading, with
 * the twelve scale roles carried verbatim from the former global
 * `Typography` singleton in `Type.kt` (which this replaces in the theme
 * path). Neo rendering must not change — pinned by
 * `EnclaveTypographySpecTest` and the Neo screenshot goldens.
 */
internal fun neoTypography(): EnclaveTypography =
    EnclaveTypography(
        uiFontFamily = EnclaveUiFontFamily,
        readingFontFamily = EnclaveReadingFontFamily,
        readingTextStyle = readingTextStyle(EnclaveReadingFontFamily),
        scale =
            EnclaveTypeScale(
                headlineLarge = typeStyleSpec(28, 36, FontWeight.Bold),
                headlineMedium = typeStyleSpec(24, 32, FontWeight.Bold),
                headlineSmall = typeStyleSpec(22, 30, FontWeight.Bold),
                titleLarge = typeStyleSpec(20, 28, FontWeight.Bold),
                titleMedium = typeStyleSpec(16, 24, FontWeight.Medium),
                titleSmall = typeStyleSpec(14, 20, FontWeight.Medium),
                bodyLarge = typeStyleSpec(16, 24, FontWeight.Normal),
                bodyMedium = typeStyleSpec(14, 20, FontWeight.Normal),
                bodySmall = typeStyleSpec(12, 16, FontWeight.Normal),
                labelLarge = typeStyleSpec(14, 20, FontWeight.Bold),
                labelMedium = typeStyleSpec(12, 16, FontWeight.Medium),
                labelSmall = typeStyleSpec(11, 16, FontWeight.Medium),
            ),
    )

/**
 * Tonal typography (ENC-38): system sans (`FontFamily.Default`) UI with the
 * bundled Source Serif 4 reading style. Scale sizes/weights are extracted
 * from Gospel `ShippopotamusTypography` so the gospel token object stays the
 * single source for the Material scale; deltas vs the former Neo `Type.kt`
 * values are recorded in the ENC-38 PR body.
 */
internal fun tonalTypography(): EnclaveTypography =
    EnclaveTypography(
        uiFontFamily = FontFamily.Default,
        readingFontFamily = EnclaveReadingFontFamily,
        readingTextStyle = readingTextStyle(EnclaveReadingFontFamily),
        scale =
            EnclaveTypeScale(
                headlineLarge = styleSpecFrom(ShippopotamusTypography.headlineLarge),
                headlineMedium = styleSpecFrom(ShippopotamusTypography.headlineMedium),
                headlineSmall = styleSpecFrom(ShippopotamusTypography.headlineSmall),
                titleLarge = styleSpecFrom(ShippopotamusTypography.titleLarge),
                titleMedium = styleSpecFrom(ShippopotamusTypography.titleMedium),
                titleSmall = styleSpecFrom(ShippopotamusTypography.titleSmall),
                bodyLarge = styleSpecFrom(ShippopotamusTypography.bodyLarge),
                bodyMedium = styleSpecFrom(ShippopotamusTypography.bodyMedium),
                bodySmall = styleSpecFrom(ShippopotamusTypography.bodySmall),
                labelLarge = styleSpecFrom(ShippopotamusTypography.labelLarge),
                labelMedium = styleSpecFrom(ShippopotamusTypography.labelMedium),
                labelSmall = styleSpecFrom(ShippopotamusTypography.labelSmall),
            ),
    )

object EnclaveThemeSpecFactory {
    fun resolve(family: EnclaveThemeId, dark: Boolean): EnclaveThemeSpec =
        when (family) {
            EnclaveThemeId.Tonal -> TonalSpec.resolve(dark)
            EnclaveThemeId.NeoBrutalist -> NeoBrutalistSpec.resolve(dark)
        }
}
