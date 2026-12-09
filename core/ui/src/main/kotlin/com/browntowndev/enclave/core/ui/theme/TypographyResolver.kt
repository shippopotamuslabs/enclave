package com.browntowndev.enclave.core.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily

/**
 * Non-composable dispatch from a resolved [EnclaveThemeSpec] to its Material 3
 * [Typography] (ENC-38), mirroring [ColorSchemeResolver]: the spec bundle
 * ([EnclaveTypography]) carries the UI family and all fifteen scale roles, so
 * the bridge in `Theme.kt` holds no family `when` and no global singleton.
 *
 * One builder serves both families (Chomp round 1): every role is built from
 * the spec scale with the spec UI family applied explicitly, per
 * UI_DESIGN_SPEC §1.4.1 ("the spec/bridge names the family per style rather
 * than inheriting an unspecified one"). Neo's scale carries the former
 * `Type.kt` singleton values verbatim on IBM Plex Sans, with display roles
 * pinned to the M3 defaults that singleton left in place; Tonal's scale is
 * extracted from Gospel `ShippopotamusTypography` on system sans.
 */
object TypographyResolver {
    fun resolve(spec: EnclaveThemeSpec): Typography {
        val scale = spec.typography.scale
        val family = spec.typography.uiFontFamily
        return Typography(
            displayLarge = style(scale.displayLarge, family),
            displayMedium = style(scale.displayMedium, family),
            displaySmall = style(scale.displaySmall, family),
            headlineLarge = style(scale.headlineLarge, family),
            headlineMedium = style(scale.headlineMedium, family),
            headlineSmall = style(scale.headlineSmall, family),
            titleLarge = style(scale.titleLarge, family),
            titleMedium = style(scale.titleMedium, family),
            titleSmall = style(scale.titleSmall, family),
            bodyLarge = style(scale.bodyLarge, family),
            bodyMedium = style(scale.bodyMedium, family),
            bodySmall = style(scale.bodySmall, family),
            labelLarge = style(scale.labelLarge, family),
            labelMedium = style(scale.labelMedium, family),
            labelSmall = style(scale.labelSmall, family),
        )
    }

    /**
     * The one shared style builder (ENC-418): builds a role's [TextStyle]
     * from its scale spec with the family applied explicitly. [resolve]
     * and the `EnclaveTypography` role properties both delegate here, so
     * feature modules never mirror this logic.
     */
    fun style(
        spec: EnclaveTextStyleSpec,
        family: FontFamily,
    ): TextStyle =
        TextStyle(
            fontFamily = family,
            fontWeight = spec.fontWeight,
            fontSize = spec.fontSize,
            lineHeight = spec.lineHeight,
            letterSpacing = spec.letterSpacing,
        )
}
