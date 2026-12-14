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
    /**
     * Semantic success accent (ENC-436, UI_DESIGN_SPEC §1.4.1): the
     * re-download Complete affordance in the local-models sheet. Tonal
     * reads the Gospel palette Success roles; Neo carries the former
     * `SuccessGreen` value verbatim.
     */
    val success: Color,
    /**
     * Fullscreen media stage (ENC-427, UI_DESIGN_SPEC §1.4.1 sanctioned
     * media exception): true black in both families and both modes — the
     * letterbox the media itself sits on, never a canvas color.
     */
    val mediaStage: Color,
    /**
     * Content over the media stage (ENC-427): white in both families and
     * both modes, for text/icons that sit directly on media or its scrim
     * gradient regardless of the family canvas polarity.
     */
    val onMedia: Color,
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
    /**
     * Locked chat user-bubble shape (ENC-419, UI_DESIGN_SPEC §2 preserve):
     * 16.dp corners with the 3.dp bottom-end tail. Identical in both
     * families — the former `EnclaveNeoTokens.userBubbleShape` value.
     */
    val userBubbleShape: Shape,
    /**
     * Locked chat input-bar shape (ENC-419, UI_DESIGN_SPEC §3 preserve):
     * rounded top edge only (4.dp top, square bottom). Identical in both
     * families — the former `EnclaveNeoTokens.inputBarShape` value.
     */
    val inputBarShape: Shape,
    /**
     * Studio prompt-header shape (ENC-782): square top edge, bottom corners
     * at the extra-small radius (4.dp in both families — the former literal
     * `RoundedCornerShape(topStart = 0.dp, topEnd = 0.dp, bottomStart =
     * extraSmallCorner, bottomEnd = extraSmallCorner)` in PromptHeaderDivider).
     */
    val promptHeaderShape: Shape,
    /**
     * Artifact document-thumbnail clip (ENC-419): 6.dp corner, identical
     * in both families — the former literal `RoundedCornerShape(6.dp)`
     * at the chat artifact-card thumbnail tile.
     */
    val thumbnailCorner: Shape,
    /**
     * Progress-indicator pill clip (ENC-420): 50% corner, identical in
     * both families — the former literal `RoundedCornerShape(50)` at the
     * download progress tracks.
     */
    val pillShape: Shape,
    /**
     * Modal bottom-sheet shape (ENC-443, UI_DESIGN_SPEC §1.4.1): top
     * corners rounded, bottom square. Tonal uses the spec
     * [extraLargeCorner] top radius (Gospel sheet treatment, §1.4.5);
     * Neo carries the former `EnclaveNeoTokens.bottomSheetShape` value
     * (4.dp top, square bottom) moved verbatim.
     */
    val sheetShape: Shape,
    /**
     * Modal bottom-sheet drag-handle shape (ENC-443): Tonal is the pill
     * clip; Neo is square hard geometry. The handle color is the spec's
     * `textMuted` role at both call sites.
     */
    val sheetHandleShape: Shape,
)

/** Locked §2 user-bubble shape (ENC-419): current values, both families. */
private val LockedUserBubbleShape: Shape =
    RoundedCornerShape(
        topStart = 16.dp,
        topEnd = 16.dp,
        bottomEnd = 3.dp,
        bottomStart = 16.dp,
    )

/** Locked §3 input-bar shape (ENC-419): current values, both families. */
private val LockedInputBarShape: Shape =
    RoundedCornerShape(
        topStart = 4.dp,
        topEnd = 4.dp,
        bottomStart = 0.dp,
        bottomEnd = 0.dp,
    )

/** Studio prompt-header shape (ENC-782): current values, both families. */
private val LockedPromptHeaderShape: Shape =
    RoundedCornerShape(
        topStart = 0.dp,
        topEnd = 0.dp,
        bottomStart = 4.dp,
        bottomEnd = 4.dp,
    )

/** Artifact document-thumbnail corner (ENC-419): current value, both families. */
private val LockedThumbnailCornerShape: Shape = RoundedCornerShape(6.dp)

/** Progress pill clip (ENC-420): 50% corner, both families. */
private val LockedPillShape: Shape = RoundedCornerShape(50)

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
    /** Locked user-bubble hard shadow offset (ENC-419): 6.dp in both families. */
    val userBubbleShadowOffset: Dp,
    val useHardShadow: Boolean,
    val hardShadowColor: Color,
)

/** One blurred-glass role style (ENC-138, Glass Bars Gospel §8.7): values only. */
@Immutable
data class EnclaveGlassStyle(
    val blurRadius: Dp,
    val tint: Color,
    val noiseFactor: Float,
)

/**
 * Per-role translucent blur-over-content treatments for bars floating over
 * scrolling media (ENC-138): top bar and bottom bar/dock, plus the
 * permanent glazed-bar hairline. Disabled specs (Neo) render those bars
 * solid/opaque instead; the per-role styles then carry zeroed values.
 * Haze styles are built from this bundle in exactly one place
 * ([GlassStyleResolver]) — composables never build styles inline.
 */
@Immutable
data class EnclaveGlass(
    val enabled: Boolean,
    val topBar: EnclaveGlassStyle,
    val bottomBar: EnclaveGlassStyle,
    val hairlineWidth: Dp,
    val hairlineColor: Color,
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
 *
 * The role properties below (ENC-418) expose each scale role as a ready
 * [TextStyle] for feature call sites, built by the one shared builder —
 * [TypographyResolver.style] — that the bridge also uses, so no module
 * mirrors the style-building logic.
 */
@Immutable
data class EnclaveTypography(
    val uiFontFamily: FontFamily,
    val readingTextStyle: TextStyle,
    val scale: EnclaveTypeScale,
) {
    val displayLarge: TextStyle
        get() = TypographyResolver.style(scale.displayLarge, uiFontFamily)

    val displayMedium: TextStyle
        get() = TypographyResolver.style(scale.displayMedium, uiFontFamily)

    val displaySmall: TextStyle
        get() = TypographyResolver.style(scale.displaySmall, uiFontFamily)

    val headlineLarge: TextStyle
        get() = TypographyResolver.style(scale.headlineLarge, uiFontFamily)

    val headlineMedium: TextStyle
        get() = TypographyResolver.style(scale.headlineMedium, uiFontFamily)

    val headlineSmall: TextStyle
        get() = TypographyResolver.style(scale.headlineSmall, uiFontFamily)

    val titleLarge: TextStyle
        get() = TypographyResolver.style(scale.titleLarge, uiFontFamily)

    val titleMedium: TextStyle
        get() = TypographyResolver.style(scale.titleMedium, uiFontFamily)

    val titleSmall: TextStyle
        get() = TypographyResolver.style(scale.titleSmall, uiFontFamily)

    val bodyLarge: TextStyle
        get() = TypographyResolver.style(scale.bodyLarge, uiFontFamily)

    val bodyMedium: TextStyle
        get() = TypographyResolver.style(scale.bodyMedium, uiFontFamily)

    val bodySmall: TextStyle
        get() = TypographyResolver.style(scale.bodySmall, uiFontFamily)

    val labelLarge: TextStyle
        get() = TypographyResolver.style(scale.labelLarge, uiFontFamily)

    val labelMedium: TextStyle
        get() = TypographyResolver.style(scale.labelMedium, uiFontFamily)

    val labelSmall: TextStyle
        get() = TypographyResolver.style(scale.labelSmall, uiFontFamily)

    /**
     * Chat status-indicator text (ENC-782 preserve-mode): the titleMedium
     * role at an off-scale 15.sp with SemiBold weight — the exact rendering
     * the chat loading/thinking indicators and ThoughtFor header shipped
     * with as a raw literal. Identical derivation in both families.
     */
    val chatIndicator: TextStyle
        get() = titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp)

    /**
     * Artifact-card badge text (ENC-782 preserve-mode): the labelSmall role
     * at an off-scale 10.sp with Black weight — the exact rendering the
     * artifact badge shipped with as a raw literal. Both families.
     */
    val artifactBadge: TextStyle
        get() = labelSmall.copy(fontWeight = FontWeight.Black, fontSize = 10.sp)

    /** Tool-call banner label letter-spacing (ENC-782 preserve-mode): 0.2.sp, both families. */
    val toolCallLetterSpacing: TextUnit
        get() = 0.2.sp

    /** Onboarding uppercase heading letter-spacing (ENC-782 preserve-mode): 1.sp, both families. */
    val onboardingHeadingLetterSpacing: TextUnit
        get() = 1.sp

    /** Onboarding uppercase subheading letter-spacing (ENC-782 preserve-mode): 0.5.sp, both families. */
    val onboardingSubheadingLetterSpacing: TextUnit
        get() = 0.5.sp

    /** Settings stat-row label letter-spacing (ENC-782 preserve-mode): 0.8.sp, both families. */
    val statLabelLetterSpacing: TextUnit
        get() = 0.8.sp
}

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
    // Single spec spacing role (ENC-418, UI_DESIGN_SPEC §1.4.1): 20.dp in
    // both families, identical to the former EnclaveNeoTokens value.
    val screenHorizontalPadding: Dp,
    // Spec metric role (ENC-420, UI_DESIGN_SPEC §1.4.1): 40.dp icon tile /
    // secondary icon button size in both families, identical to the former
    // EnclaveNeoTokens value.
    val iconTileSize: Dp,
)

/**
 * Tonal glass (ENC-138, Glass Bars Gospel): every tint derives from an
 * [EnclaveColors] role at the gospel alpha, in both modes — the gospel
 * hexes are the dark-mode values of these roles, and light mode reads the
 * light roles at the same alphas. Role map: topBar ← `surfaceBase`
 * (bg-base) @65%, bottomBar ← `surfaceRaised` (surface-1) @75%, hairline ←
 * `borderSubtle` (border-default, gospel #2A2E39 dark) @40%.
 */
internal fun tonalGlass(colors: EnclaveColors): EnclaveGlass =
    EnclaveGlass(
        enabled = true,
        topBar =
            EnclaveGlassStyle(
                blurRadius = 24.dp,
                tint = colors.surfaceBase.copy(alpha = 0.65f),
                noiseFactor = 0.5f,
            ),
        bottomBar =
            EnclaveGlassStyle(
                blurRadius = 20.dp,
                tint = colors.surfaceRaised.copy(alpha = 0.75f),
                noiseFactor = 0.5f,
            ),
        hairlineWidth = 1.dp,
        hairlineColor = colors.borderSubtle.copy(alpha = 0.40f),
    )

/** Neo glass: disabled (opaque), zeroed styles, today's neo hairline. */
internal fun opaqueGlass(colors: EnclaveColors): EnclaveGlass {
    val zeroed =
        EnclaveGlassStyle(
            blurRadius = 0.dp,
            tint = Color.Transparent,
            noiseFactor = 0f,
        )
    return EnclaveGlass(
        enabled = false,
        topBar = zeroed,
        bottomBar = zeroed,
        hairlineWidth = EnclaveNeoTokens.borderWidth,
        hairlineColor = colors.borderStrong,
    )
}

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
        userBubbleShape = LockedUserBubbleShape,
        inputBarShape = LockedInputBarShape,
        promptHeaderShape = LockedPromptHeaderShape,
        thumbnailCorner = LockedThumbnailCornerShape,
        pillShape = LockedPillShape,
        sheetShape =
            RoundedCornerShape(
                topStart = ShippopotamusShapeScale.extraLarge,
                topEnd = ShippopotamusShapeScale.extraLarge,
                bottomStart = 0.dp,
                bottomEnd = 0.dp,
            ),
        sheetHandleShape = LockedPillShape,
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
        userBubbleShape = LockedUserBubbleShape,
        inputBarShape = LockedInputBarShape,
        promptHeaderShape = LockedPromptHeaderShape,
        thumbnailCorner = LockedThumbnailCornerShape,
        pillShape = LockedPillShape,
        sheetShape =
            RoundedCornerShape(
                topStart = EnclaveNeoTokens.cornerRadius,
                topEnd = EnclaveNeoTokens.cornerRadius,
                bottomStart = 0.dp,
                bottomEnd = 0.dp,
            ),
        sheetHandleShape = RoundedCornerShape(0.dp),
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
