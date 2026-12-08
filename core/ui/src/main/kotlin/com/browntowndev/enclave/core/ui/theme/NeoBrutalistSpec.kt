package com.browntowndev.enclave.core.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Enclave neo-brutalist family: peach-on-charcoal dark, slate light, hard shadows. */
object NeoBrutalistSpec {
    fun resolve(dark: Boolean): EnclaveThemeSpec = if (dark) darkSpec() else lightSpec()

    private fun darkSpec(): EnclaveThemeSpec {
        val colors =
            EnclaveColors(
                accent = PeachAccent,
                onAccent = Color.Black,
                accentMuted = PeachVariant,
                surfaceBase = DarkBackground,
                surfaceRaised = DarkSurface,
                surfaceSunken = DarkSurfaceVariant,
                borderStrong = DarkNeoBorder,
                borderSubtle = DarkOutline,
                textPrimary = DarkOnBackground,
                textMuted = DarkOnSurfaceVariant,
                error = ErrorRed,
                onError = OnErrorWhite,
                success = SuccessGreen,
                mediaStage = Color.Black,
                onMedia = Color.White,
            )
        return EnclaveThemeSpec(
            id = EnclaveThemeId.NeoBrutalist,
            dark = true,
            colors = colors,
            shapes = neoBrutalistShapes(),
            elevations = EnclaveElevations(
                cardShadowOffset = EnclaveNeoTokens.buttonShadowOffsetDark,
                buttonShadowOffset = EnclaveNeoTokens.buttonShadowOffsetDark,
                userBubbleShadowOffset = 6.dp,
                useHardShadow = true,
                hardShadowColor = DarkNeoShadow,
            ),
            glass = opaqueGlass(colors),
            typography = neoTypography(),
            surfacePolicy = neoSurfacePolicy(),
            screenHorizontalPadding = 20.dp,
            iconTileSize = 40.dp,
        )
    }

    private fun lightSpec(): EnclaveThemeSpec {
        val colors =
            EnclaveColors(
                accent = PurpleLightPrimary,
                onAccent = Color.White,
                accentMuted = GoldVariant,
                surfaceBase = LightBackground,
                surfaceRaised = LightSurface,
                surfaceSunken = LightSurface,
                borderStrong = LightNeoBorder,
                borderSubtle = LightOutline,
                textPrimary = LightOnBackground,
                textMuted = LightOnBackground,
                error = ErrorRed,
                onError = OnErrorWhite,
                success = SuccessGreen,
                mediaStage = Color.Black,
                onMedia = Color.White,
            )
        return EnclaveThemeSpec(
            id = EnclaveThemeId.NeoBrutalist,
            dark = false,
            colors = colors,
            shapes = neoBrutalistShapes(),
            elevations = EnclaveElevations(
                cardShadowOffset = EnclaveNeoTokens.buttonShadowOffsetLight,
                buttonShadowOffset = EnclaveNeoTokens.buttonShadowOffsetLight,
                userBubbleShadowOffset = 6.dp,
                useHardShadow = true,
                hardShadowColor = LightNeoShadow,
            ),
            glass = opaqueGlass(colors),
            typography = neoTypography(),
            surfacePolicy = neoSurfacePolicy(),
            screenHorizontalPadding = 20.dp,
            iconTileSize = 40.dp,
        )
    }
}
