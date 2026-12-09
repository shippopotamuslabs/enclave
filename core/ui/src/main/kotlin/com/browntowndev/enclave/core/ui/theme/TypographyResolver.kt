package com.browntowndev.enclave.core.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily

/**
 * Non-composable dispatch from a resolved [EnclaveThemeSpec] to its Material 3
 * [Typography] (ENC-38), mirroring [ColorSchemeResolver]: the spec already
 * carries its family ([EnclaveThemeSpec.id]) and its typography bundle
 * (families + reading style + scale), so the bridge in `Theme.kt` holds no
 * family `when` and no global singleton.
 *
 * Neo builds the twelve roles from the spec scale on IBM Plex Sans — the
 * values formerly held by the global `Typography` singleton in `Type.kt`,
 * moved verbatim; display roles keep the Material defaults exactly as the
 * singleton left them. Tonal builds the same twelve roles from the spec
 * scale (extracted from Gospel `ShippopotamusTypography` in
 * `tonalTypography()`) on system sans, and takes the three display roles
 * from `ShippopotamusTypography` with the spec UI family applied explicitly,
 * per UI_DESIGN_SPEC §1.4.1 ("the spec/bridge names the family per style
 * rather than inheriting an unspecified one").
 */
object TypographyResolver {
    fun resolve(spec: EnclaveThemeSpec): Typography =
        when (spec.id) {
            EnclaveThemeId.Tonal -> tonalTypography(spec)
            EnclaveThemeId.NeoBrutalist -> neoTypography(spec)
        }

    private fun neoTypography(spec: EnclaveThemeSpec): Typography {
        val scale = spec.typography.scale
        val family = spec.typography.uiFontFamily
        return Typography(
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

    private fun tonalTypography(spec: EnclaveThemeSpec): Typography {
        val scale = spec.typography.scale
        val family = spec.typography.uiFontFamily
        return Typography(
            displayLarge = ShippopotamusTypography.displayLarge.copy(fontFamily = family),
            displayMedium = ShippopotamusTypography.displayMedium.copy(fontFamily = family),
            displaySmall = ShippopotamusTypography.displaySmall.copy(fontFamily = family),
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

    private fun style(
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
