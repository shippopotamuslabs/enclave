package com.browntowndev.enclave.core.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Typography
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
    val extraSmallCorner: Dp,
    val smallCorner: Dp,
    val mediumCorner: Dp,
    val largeCorner: Dp,
    val extraLargeCorner: Dp,
    /** Button press morph (ENC-137, Button Shape Gospel §8.6) as one coherent spec value. */
    val buttonPressMorph: EnclaveButtonPressMorph,
)

/**
 * Button press morph (ENC-137): resting corner, pressed corner, and press
 * scale travel together. Tonal currently rests square (medium corner, pill
 * pending ratification) and presses to 0.96 scale with corners unchanged.
 * Neo: [noMorph] — equal corners and 1.0f scale, so no morph renders.
 */
@Immutable
data class EnclaveButtonPressMorph(
    val restCorner: Dp,
    val pressedCorner: Dp,
    val pressScale: Float,
) {
    companion object {
        /** No-morph press: rest and pressed corners equal, scale 1.0f (Neo). */
        fun noMorph(corner: Dp): EnclaveButtonPressMorph =
            EnclaveButtonPressMorph(
                restCorner = corner,
                pressedCorner = corner,
                pressScale = 1.0f,
            )
    }
}

/**
 * Surface border policy carried by the spec (ENC-39, UI_DESIGN_SPEC §1.4.4):
 * the default (filled) border width and the outlined-variant border width.
 * Tonal fills are borderless by default (0.dp) with a 1.dp outlined border;
 * Neo is bordered at [EnclaveNeoTokens.borderWidth] in both variants,
 * exactly as before. This policy is the sole source for border widths.
 * The outlined Tonal border color is the spec's `outlineVariant` tier
 * (`colors.borderSubtle`), resolved at the call site.
 */
@Immutable
data class EnclaveSurfacePolicy(
    val defaultBorderWidth: Dp,
    val outlinedBorderWidth: Dp,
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
 * All fifteen M3 text roles (ENC-38, Chomp round 1): both families carry the
 * full scale in the spec bundle, and `TypographyResolver` reads every role
 * from here — no role bypasses the spec. Tonal fills display roles from
 * Gospel `ShippopotamusTypography`; Neo pins display roles to the former
 * M3-default values the global `Typography` singleton left in place.
 */
@Immutable
data class EnclaveTypeScale(
    val displayLarge: EnclaveTextStyleSpec,
    val displayMedium: EnclaveTextStyleSpec,
    val displaySmall: EnclaveTextStyleSpec,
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
 * Typography bundle carried by the spec (ENC-38): the UI font family, the
 * long-form reading style, and the family type scale. The reading style is
 * the single source for the reading family — consumers derive it via
 * `readingTextStyle.fontFamily` (no separate family field). The complete
 * M3 `Typography` is derived from this bundle at the `Theme.kt` bridge
 * (`TypographyResolver`), mirroring `ColorSchemeResolver` for colors
 * (ENC-37).
 */
@Immutable
data class EnclaveTypography(
    val uiFontFamily: FontFamily,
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
    val surfacePolicy: EnclaveSurfacePolicy,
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

internal fun tonalShapes(): EnclaveShapes {
    val mediumCorner = ShippopotamusShapeScale.medium
    return EnclaveShapes(
        panel = RoundedCornerShape(mediumCorner),
        extraSmallCorner = ShippopotamusShapeScale.extraSmall,
        smallCorner = ShippopotamusShapeScale.small,
        mediumCorner = mediumCorner,
        largeCorner = ShippopotamusShapeScale.large,
        extraLargeCorner = ShippopotamusShapeScale.extraLarge,
        buttonPressMorph =
            EnclaveButtonPressMorph(
                restCorner = mediumCorner,
                pressedCorner = mediumCorner,
                pressScale = ShippopotamusButtonPressedScale,
            ),
    )
}

internal fun neoBrutalistShapes(): EnclaveShapes {
    val mediumCorner = EnclaveNeoTokens.cornerRadius
    return EnclaveShapes(
        panel = RoundedCornerShape(mediumCorner),
        extraSmallCorner = EnclaveNeoTokens.cornerRadius,
        smallCorner = EnclaveNeoTokens.cornerRadius,
        mediumCorner = mediumCorner,
        largeCorner = EnclaveNeoTokens.cornerRadius,
        extraLargeCorner = EnclaveNeoTokens.cornerRadius,
        buttonPressMorph = EnclaveButtonPressMorph.noMorph(mediumCorner),
    )
}

/** Tonal surface policy (ENC-39): filled surfaces borderless, outlined 1.dp. */
internal fun tonalSurfacePolicy(): EnclaveSurfacePolicy =
    EnclaveSurfacePolicy(
        defaultBorderWidth = 0.dp,
        outlinedBorderWidth = 1.dp,
    )

/** Neo surface policy (ENC-39): always bordered at the neo border width, as today. */
internal fun neoSurfacePolicy(): EnclaveSurfacePolicy =
    EnclaveSurfacePolicy(
        defaultBorderWidth = EnclaveNeoTokens.borderWidth,
        outlinedBorderWidth = EnclaveNeoTokens.borderWidth,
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
 * path) and display roles pinned to that singleton's M3 defaults (extracted
 * from a baseline `Typography()` so the pinned values cannot drift from
 * Material). The reading style is the canonical [LlmBodyTextStyle] from
 * `Type.kt` — the single definition both specs reference. Neo rendering
 * must not change — pinned by `EnclaveTypographySpecTest` and the Neo
 * screenshot goldens.
 */
internal fun neoTypography(): EnclaveTypography =
    EnclaveTypography(
        uiFontFamily = EnclaveUiFontFamily,
        readingTextStyle = LlmBodyTextStyle,
        scale =
            EnclaveTypeScale(
                displayLarge = styleSpecFrom(Typography().displayLarge),
                displayMedium = styleSpecFrom(Typography().displayMedium),
                displaySmall = styleSpecFrom(Typography().displaySmall),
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
 * bundled Source Serif 4 reading style (the canonical [LlmBodyTextStyle]
 * from `Type.kt`, shared with Neo). All fifteen scale roles — display
 * included — are extracted from Gospel `ShippopotamusTypography` so the
 * gospel token object stays the single source for the Material scale;
 * deltas vs the former Neo `Type.kt` values are recorded in the ENC-38
 * PR body.
 */
internal fun tonalTypography(): EnclaveTypography =
    EnclaveTypography(
        uiFontFamily = FontFamily.Default,
        readingTextStyle = LlmBodyTextStyle,
        scale =
            EnclaveTypeScale(
                displayLarge = styleSpecFrom(ShippopotamusTypography.displayLarge),
                displayMedium = styleSpecFrom(ShippopotamusTypography.displayMedium),
                displaySmall = styleSpecFrom(ShippopotamusTypography.displaySmall),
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
