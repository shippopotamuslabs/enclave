package com.browntowndev.enclave.core.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.pow

class EnclaveThemeSpecTest {
    @Test
    fun factory_resolvesRequestedFamilyAndDarkFlag() {
        val neoDark = EnclaveThemeSpecFactory.resolve(EnclaveThemeId.NeoBrutalist, dark = true)
        val tonalLight = EnclaveThemeSpecFactory.resolve(EnclaveThemeId.Tonal, dark = false)

        assertEquals(EnclaveThemeId.NeoBrutalist, neoDark.id)
        assertTrue(neoDark.dark)
        assertEquals(EnclaveThemeId.Tonal, tonalLight.id)
        assertFalse(tonalLight.dark)
    }

    @Test
    fun mediaStageAndOnMedia_areTrueBlackAndWhiteInBothFamiliesAndModes() {
        for (family in EnclaveThemeId.entries) {
            for (dark in listOf(true, false)) {
                val spec = EnclaveThemeSpecFactory.resolve(family, dark = dark)
                assertEquals(Color.Black, spec.colors.mediaStage)
                assertEquals(Color.White, spec.colors.onMedia)
            }
        }
    }

    @Test
    fun neo_usesHardShadowAndNeoGeometry_tonalDoesNot() {
        val neo = NeoBrutalistSpec.resolve(dark = true)
        val tonal = TonalSpec.resolve(dark = true)

        assertTrue(neo.elevations.useHardShadow)
        assertEquals(EnclaveNeoTokens.cornerRadius, neo.shapes.mediumCorner)
        assertEquals(EnclaveNeoTokens.borderWidth, neo.surfacePolicy.defaultBorderWidth)
        assertEquals(EnclaveNeoTokens.borderWidth, neo.surfacePolicy.outlinedBorderWidth)
        assertFalse(tonal.elevations.useHardShadow)
        assertEquals(0.dp, tonal.elevations.buttonShadowOffset)
        assertEquals(12.dp, tonal.shapes.mediumCorner)
        assertEquals(1.dp, tonal.surfacePolicy.outlinedBorderWidth)
    }

    @Test
    fun sheetShapes_tonalExtraLargeTopAndPillHandle_neoFourDpTopAndSquareHandle_bothModes() {
        for (dark in listOf(true, false)) {
            val tonal = TonalSpec.resolve(dark = dark)
            assertEquals(
                RoundedCornerShape(
                    topStart = ShippopotamusShapeScale.extraLarge,
                    topEnd = ShippopotamusShapeScale.extraLarge,
                    bottomStart = 0.dp,
                    bottomEnd = 0.dp,
                ),
                tonal.shapes.sheetShape,
            )
            assertEquals(RoundedCornerShape(50), tonal.shapes.sheetHandleShape)
            assertEquals(tonal.shapes.extraLargeCorner, ShippopotamusShapeScale.extraLarge)

            val neo = NeoBrutalistSpec.resolve(dark = dark)
            assertEquals(
                RoundedCornerShape(
                    topStart = EnclaveNeoTokens.cornerRadius,
                    topEnd = EnclaveNeoTokens.cornerRadius,
                    bottomStart = 0.dp,
                    bottomEnd = 0.dp,
                ),
                neo.shapes.sheetShape,
            )
            assertEquals(RoundedCornerShape(0.dp), neo.shapes.sheetHandleShape)
        }
    }

    @Test
    fun neoDark_keepsPeachAccent_tonalUsesGospelTokens() {
        assertEquals(PeachAccent, NeoBrutalistSpec.resolve(dark = true).colors.accent)
        assertEquals(ShippopotamusPaletteLight.Accent, TonalSpec.resolve(dark = false).colors.accent)
        assertEquals(ShippopotamusPalette.Accent, TonalSpec.resolve(dark = true).colors.accent)
    }

    @Test
    fun tonalDark_allRolesPointAtGospelDarkTokens() {
        val colors = TonalSpec.resolve(dark = true).colors
        assertEquals(ShippopotamusPalette.BgBase, colors.onAccent)
        assertEquals(ShippopotamusPalette.AccentDeep, colors.accentMuted)
        assertEquals(ShippopotamusPalette.BgBase, colors.surfaceBase)
        assertEquals(ShippopotamusPalette.Surface1, colors.surfaceRaised)
        assertEquals(ShippopotamusPalette.BgSubtle, colors.surfaceSunken)
        assertEquals(ShippopotamusPalette.BorderStrong, colors.borderStrong)
        assertEquals(ShippopotamusPalette.BorderDefault, colors.borderSubtle)
        assertEquals(ShippopotamusPalette.TextPrimary, colors.textPrimary)
        assertEquals(ShippopotamusPalette.TextSecondary, colors.textMuted)
        assertEquals(ShippopotamusPalette.Danger, colors.error)
        assertEquals(ShippopotamusPalette.BgBase, colors.onError)
    }

    @Test
    fun tonalLight_allRolesPointAtGospelLightTokens() {
        val colors = TonalSpec.resolve(dark = false).colors
        assertEquals(ShippopotamusPaletteLight.Surface1, colors.onAccent)
        // F4: light accentMuted pairs with onTertiary textPrimary (#1B1C22) via
        // Theme.kt; AccentBorderSubtle (#7A7CFF, ~4.98:1) replaces AccentDeep (~1.67:1).
        assertEquals(ShippopotamusPaletteLight.AccentBorderSubtle, colors.accentMuted)
        assertEquals(ShippopotamusPaletteLight.BgBase, colors.surfaceBase)
        assertEquals(ShippopotamusPaletteLight.Surface1, colors.surfaceRaised)
        assertEquals(ShippopotamusPaletteLight.BgSubtle, colors.surfaceSunken)
        assertEquals(ShippopotamusPaletteLight.BorderStrong, colors.borderStrong)
        assertEquals(ShippopotamusPaletteLight.BorderDefault, colors.borderSubtle)
        assertEquals(ShippopotamusPaletteLight.TextPrimary, colors.textPrimary)
        assertEquals(ShippopotamusPaletteLight.TextSecondary, colors.textMuted)
        assertEquals(ShippopotamusPaletteLight.Danger, colors.error)
        assertEquals(ShippopotamusPaletteLight.Surface1, colors.onError)
    }

    @Test
    fun glass_tonalPerRoleGospelStylesFromColorRoles_bothModes() {
        // ENC-138: tints derive from EnclaveColors roles at gospel alphas;
        // light mode uses the light roles at the same alphas.
        for (dark in listOf(true, false)) {
            val spec = TonalSpec.resolve(dark = dark)
            val glass = spec.glass
            val colors = spec.colors

            assertTrue(glass.enabled, "dark=$dark")
            assertEquals(24.dp, glass.topBar.blurRadius, "dark=$dark")
            assertEquals(colors.surfaceBase.copy(alpha = 0.65f), glass.topBar.tint, "dark=$dark")
            assertEquals(0.5f, glass.topBar.noiseFactor, "dark=$dark")
            assertEquals(20.dp, glass.bottomBar.blurRadius, "dark=$dark")
            assertEquals(colors.surfaceRaised.copy(alpha = 0.75f), glass.bottomBar.tint, "dark=$dark")
            assertEquals(0.5f, glass.bottomBar.noiseFactor, "dark=$dark")
            assertEquals(1.dp, glass.hairlineWidth, "dark=$dark")
            assertEquals(colors.borderSubtle.copy(alpha = 0.40f), glass.hairlineColor, "dark=$dark")
        }
    }

    @Test
    fun glass_neoDisabledZeroedStyles_neoHairline_bothModes() {
        for (dark in listOf(true, false)) {
            val spec = NeoBrutalistSpec.resolve(dark = dark)
            val glass = spec.glass

            assertFalse(glass.enabled, "dark=$dark")
            for (style in listOf(glass.topBar, glass.bottomBar)) {
                assertEquals(0.dp, style.blurRadius, "dark=$dark")
                assertEquals(0f, style.noiseFactor, "dark=$dark")
            }
            assertEquals(EnclaveNeoTokens.borderWidth, glass.hairlineWidth, "dark=$dark")
            assertEquals(spec.colors.borderStrong, glass.hairlineColor, "dark=$dark")
        }
    }

    @Test
    fun tonal_accentMutedVsTextPrimary_meetsWcag45InDarkAndLight() {
        val dark = TonalSpec.resolve(dark = true).colors
        val light = TonalSpec.resolve(dark = false).colors

        val darkRatio = wcagContrastRatio(dark.accentMuted, dark.textPrimary)
        val lightRatio = wcagContrastRatio(light.accentMuted, light.textPrimary)

        assertTrue(darkRatio >= 4.5, "Tonal dark accentMuted vs textPrimary was $darkRatio:1")
        assertTrue(lightRatio >= 4.5, "Tonal light accentMuted vs textPrimary was $lightRatio:1")
    }

    // ENC-45 rollout audit pins: primary actions, labels, and muted text on every
    // spec surface tier in both modes. Tightest audited pairs: light accent on
    // surfaceSunken 4.57:1, light success on surfaceBase 4.63:1. Success on the
    // light sunken tier (4.32:1) is a filed advisory, deliberately not pinned.
    @Test
    fun tonal_primaryLabelAndMutedPairs_meetWcag45BothModes() {
        listOf(true, false).forEach { dark ->
            val colors = TonalSpec.resolve(dark = dark).colors
            val surfaces =
                listOf(
                    "surfaceBase" to colors.surfaceBase,
                    "surfaceRaised" to colors.surfaceRaised,
                    "surfaceSunken" to colors.surfaceSunken,
                )
            val pairs =
                mutableListOf<Pair<String, Pair<Color, Color>>>()
            pairs.add("onAccent on accent" to (colors.onAccent to colors.accent))
            pairs.add("onError on error" to (colors.onError to colors.error))
            surfaces.forEach { (name, surface) ->
                pairs.add("accent on $name" to (colors.accent to surface))
                pairs.add("textPrimary on $name" to (colors.textPrimary to surface))
                pairs.add("textMuted on $name" to (colors.textMuted to surface))
                pairs.add("error on $name" to (colors.error to surface))
            }
            pairs.add("success on surfaceBase" to (colors.success to colors.surfaceBase))
            pairs.add("success on surfaceRaised" to (colors.success to colors.surfaceRaised))
            pairs.forEach { (label, pair) ->
                val ratio = wcagContrastRatio(pair.first, pair.second)
                assertTrue(ratio >= 4.5, "Tonal dark=$dark $label was $ratio:1")
            }
        }
    }

    @Test
    fun tonalScheme_dark_allDerivedRolesPointAtGospelDarkTokens() {
        val scheme = TonalColorScheme.resolve(TonalSpec.resolve(dark = true))
        assertEquals(ShippopotamusPalette.Accent, scheme.primary)
        assertEquals(ShippopotamusPalette.AccentMutedBg, scheme.primaryContainer)
        assertEquals(ShippopotamusPalette.Accent, scheme.onPrimaryContainer)
        assertEquals(ShippopotamusPalette.AccentDeep, scheme.tertiary)
        assertEquals(ShippopotamusPalette.TextPrimary, scheme.onTertiary)
        assertEquals(ShippopotamusPalette.AccentActive, scheme.tertiaryContainer)
        assertEquals(ShippopotamusPalette.Surface2, scheme.errorContainer)
        assertEquals(ShippopotamusPalette.Danger, scheme.onErrorContainer)
        assertEquals(ShippopotamusPalette.BgBase, scheme.surfaceContainerLowest)
        assertEquals(ShippopotamusPalette.BgSubtle, scheme.surfaceContainerLow)
        assertEquals(ShippopotamusPalette.Surface1, scheme.surfaceContainer)
        assertEquals(ShippopotamusPalette.Surface2, scheme.surfaceContainerHigh)
        assertEquals(ShippopotamusPalette.Surface3, scheme.surfaceContainerHighest)
        assertEquals(ShippopotamusPalette.Surface3, scheme.surfaceBright)
        assertEquals(ShippopotamusPalette.BgBase, scheme.surfaceDim)
        assertEquals(ShippopotamusPalette.TextPrimary, scheme.inverseSurface)
        assertEquals(ShippopotamusPalette.BgBase, scheme.inverseOnSurface)
        assertEquals(ShippopotamusPalette.AccentDeep, scheme.inversePrimary)
        assertEquals(ShippopotamusPalette.BgScrim, scheme.scrim)
        assertEquals(ShippopotamusPalette.Accent, scheme.surfaceTint)
        assertEquals(ShippopotamusPalette.Accent, scheme.primaryFixed)
        assertEquals(ShippopotamusPalette.AccentActive, scheme.primaryFixedDim)
        assertEquals(ShippopotamusPalette.AccentDeep, scheme.tertiaryFixed)
        assertEquals(ShippopotamusPalette.AccentBorderSubtle, scheme.tertiaryFixedDim)
    }

    @Test
    fun tonalScheme_light_allDerivedRolesPointAtGospelLightTokens() {
        val scheme = TonalColorScheme.resolve(TonalSpec.resolve(dark = false))
        assertEquals(ShippopotamusPaletteLight.Accent, scheme.primary)
        assertEquals(ShippopotamusPaletteLight.AccentMutedBg, scheme.primaryContainer)
        assertEquals(ShippopotamusPaletteLight.AccentDeep, scheme.onPrimaryContainer)
        assertEquals(ShippopotamusPaletteLight.AccentBorderSubtle, scheme.tertiary)
        assertEquals(ShippopotamusPaletteLight.TextPrimary, scheme.onTertiary)
        assertEquals(ShippopotamusPaletteLight.Accent, scheme.tertiaryContainer)
        assertEquals(ShippopotamusPaletteLight.BgSubtle, scheme.errorContainer)
        assertEquals(ShippopotamusPaletteLight.Danger, scheme.onErrorContainer)
        assertEquals(ShippopotamusPaletteLight.Surface1, scheme.surfaceContainerLowest)
        assertEquals(ShippopotamusPaletteLight.BgBase, scheme.surfaceContainerLow)
        assertEquals(ShippopotamusPaletteLight.Surface2, scheme.surfaceContainer)
        assertEquals(ShippopotamusPaletteLight.BgSubtle, scheme.surfaceContainerHigh)
        assertEquals(ShippopotamusPaletteLight.BorderSubtle, scheme.surfaceContainerHighest)
        assertEquals(ShippopotamusPaletteLight.Surface1, scheme.surfaceBright)
        assertEquals(ShippopotamusPaletteLight.BgSubtle, scheme.surfaceDim)
        assertEquals(ShippopotamusPaletteLight.TextPrimary, scheme.inverseSurface)
        assertEquals(ShippopotamusPaletteLight.BgBase, scheme.inverseOnSurface)
        assertEquals(ShippopotamusPaletteLight.AccentBorderSubtle, scheme.inversePrimary)
        assertEquals(ShippopotamusPaletteLight.BgScrim, scheme.scrim)
        assertEquals(ShippopotamusPaletteLight.Accent, scheme.surfaceTint)
        assertEquals(ShippopotamusPaletteLight.Accent, scheme.primaryFixed)
        assertEquals(ShippopotamusPaletteLight.AccentHover, scheme.primaryFixedDim)
        assertEquals(ShippopotamusPaletteLight.AccentBorderSubtle, scheme.tertiaryFixed)
        assertEquals(ShippopotamusPaletteLight.Accent, scheme.tertiaryFixedDim)
    }

    @Test
    fun tonalScheme_borderHierarchy_outlineStrongDiffersFromOutlineVariantBothModes() {
        val dark = TonalColorScheme.resolve(TonalSpec.resolve(dark = true))
        val light = TonalColorScheme.resolve(TonalSpec.resolve(dark = false))

        assertEquals(ShippopotamusPalette.BorderStrong, dark.outline)
        assertEquals(ShippopotamusPalette.BorderDefault, dark.outlineVariant)
        assertNotEquals(dark.outline, dark.outlineVariant)
        assertEquals(ShippopotamusPaletteLight.BorderStrong, light.outline)
        assertEquals(ShippopotamusPaletteLight.BorderDefault, light.outlineVariant)
        assertNotEquals(light.outline, light.outlineVariant)
    }

    @Test
    fun tonalScheme_mutedText_separatedFromPrimaryTextBothModes() {
        val dark = TonalColorScheme.resolve(TonalSpec.resolve(dark = true))
        val light = TonalColorScheme.resolve(TonalSpec.resolve(dark = false))

        assertNotEquals(dark.onSurfaceVariant, dark.onSurface)
        assertNotEquals(light.onSurfaceVariant, light.onSurface)
        assertEquals(ShippopotamusPalette.TextSecondary, dark.onSurfaceVariant)
        assertEquals(ShippopotamusPaletteLight.TextSecondary, light.onSurfaceVariant)
    }

    @Test
    fun tonalScheme_lightMutedText_meetsWcag45AgainstSurfaceAndSurfaceVariant() {
        val light = TonalColorScheme.resolve(TonalSpec.resolve(dark = false))

        val onSurfaceRatio = wcagContrastRatio(light.onSurfaceVariant, light.surface)
        val onVariantRatio = wcagContrastRatio(light.onSurfaceVariant, light.surfaceVariant)
        assertTrue(onSurfaceRatio >= 4.5, "Tonal light onSurfaceVariant vs surface was $onSurfaceRatio:1")
        assertTrue(onVariantRatio >= 4.5, "Tonal light onSurfaceVariant vs surfaceVariant was $onVariantRatio:1")
    }

    @Test
    fun tonalScheme_surfaceTiers_followGospelRampOrderingBothModes() {
        val dark = TonalColorScheme.resolve(TonalSpec.resolve(dark = true))
        val darkLuminances =
            listOf(
                dark.surfaceContainerLowest,
                dark.surfaceContainerLow,
                dark.surfaceContainer,
                dark.surfaceContainerHigh,
                dark.surfaceContainerHighest,
            ).map { wcagRelativeLuminance(it) }
        // Dark Gospel ramp climbs: each container tier is lighter than the last.
        assertTrue(darkLuminances.zipWithNext().all { (lower, higher) -> higher > lower }, "dark tiers $darkLuminances")
        assertTrue(wcagRelativeLuminance(dark.surfaceContainerLowest) < wcagRelativeLuminance(dark.surface))
        assertTrue(wcagRelativeLuminance(dark.surface) < wcagRelativeLuminance(dark.surfaceContainerHighest))

        val light = TonalColorScheme.resolve(TonalSpec.resolve(dark = false))
        val lightLuminances =
            listOf(
                light.surfaceContainerLowest,
                light.surfaceContainerLow,
                light.surfaceContainer,
                light.surfaceContainerHigh,
                light.surfaceContainerHighest,
            ).map { wcagRelativeLuminance(it) }
        // Light Gospel elevation inverts: raised is brighter, so containers
        // descend from white; surface ties Lowest (Surface1==Surface3 white).
        assertTrue(lightLuminances.zipWithNext().all { (higher, lower) -> lower < higher }, "light tiers $lightLuminances")
        assertEquals(wcagRelativeLuminance(light.surfaceContainerLowest), wcagRelativeLuminance(light.surface))
        assertTrue(wcagRelativeLuminance(light.surface) > wcagRelativeLuminance(light.surfaceContainerHighest))
    }

    @Test
    fun tonalScheme_noBaselineLeakage_derivedRolesDifferFromFrameworkDefaults() {
        val dark = TonalColorScheme.resolve(TonalSpec.resolve(dark = true))
        val darkDefault = darkColorScheme()
        assertNotEquals(darkDefault.scrim, dark.scrim)
        assertNotEquals(darkDefault.surfaceContainerHighest, dark.surfaceContainerHighest)
        assertNotEquals(darkDefault.outline, dark.outline)
        assertNotEquals(darkDefault.primaryContainer, dark.primaryContainer)
        assertNotEquals(darkDefault.surfaceTint, dark.surfaceTint)

        val light = TonalColorScheme.resolve(TonalSpec.resolve(dark = false))
        val lightDefault = lightColorScheme()
        assertNotEquals(lightDefault.scrim, light.scrim)
        assertNotEquals(lightDefault.surfaceContainerHighest, light.surfaceContainerHighest)
        assertNotEquals(lightDefault.outline, light.outline)
        assertNotEquals(lightDefault.primaryContainer, light.primaryContainer)
        assertNotEquals(lightDefault.surfaceTint, light.surfaceTint)
    }

    @Test
    fun tonalScheme_fixedPairs_meetWcag45BothModes() {
        val dark = TonalColorScheme.resolve(TonalSpec.resolve(dark = true))
        val darkPairs =
            listOf(
                Triple("dark onPrimaryFixed/primaryFixed", dark.onPrimaryFixed, dark.primaryFixed),
                Triple("dark onPrimaryFixedVariant/primaryFixedDim", dark.onPrimaryFixedVariant, dark.primaryFixedDim),
                Triple("dark onSecondaryFixed/secondaryFixed", dark.onSecondaryFixed, dark.secondaryFixed),
                Triple(
                    "dark onSecondaryFixedVariant/secondaryFixedDim",
                    dark.onSecondaryFixedVariant,
                    dark.secondaryFixedDim,
                ),
                Triple("dark onTertiaryFixed/tertiaryFixed", dark.onTertiaryFixed, dark.tertiaryFixed),
                Triple("dark onTertiaryFixedVariant/tertiaryFixedDim", dark.onTertiaryFixedVariant, dark.tertiaryFixedDim),
            )
        val light = TonalColorScheme.resolve(TonalSpec.resolve(dark = false))
        val lightPairs =
            listOf(
                Triple("light onPrimaryFixed/primaryFixed", light.onPrimaryFixed, light.primaryFixed),
                Triple(
                    "light onPrimaryFixedVariant/primaryFixedDim",
                    light.onPrimaryFixedVariant,
                    light.primaryFixedDim,
                ),
                Triple("light onSecondaryFixed/secondaryFixed", light.onSecondaryFixed, light.secondaryFixed),
                Triple(
                    "light onSecondaryFixedVariant/secondaryFixedDim",
                    light.onSecondaryFixedVariant,
                    light.secondaryFixedDim,
                ),
                Triple("light onTertiaryFixed/tertiaryFixed", light.onTertiaryFixed, light.tertiaryFixed),
                Triple(
                    "light onTertiaryFixedVariant/tertiaryFixedDim",
                    light.onTertiaryFixedVariant,
                    light.tertiaryFixedDim,
                ),
            )

        for ((label, content, background) in darkPairs + lightPairs) {
            val ratio = wcagContrastRatio(content, background)
            assertTrue(ratio >= 4.5, "$label was $ratio:1")
        }
    }

    @Test
    fun colorSchemeResolver_neoMappingMatchesSpecAndTonalDelegates() {
        val neoDarkSpec = NeoBrutalistSpec.resolve(dark = true)
        val neoDark = ColorSchemeResolver.resolve(neoDarkSpec)
        assertEquals(neoDarkSpec.colors.accent, neoDark.primary)
        assertEquals(neoDarkSpec.colors.onAccent, neoDark.onPrimary)
        assertEquals(neoDarkSpec.colors.surfaceSunken, neoDark.primaryContainer)
        assertEquals(neoDarkSpec.colors.accentMuted, neoDark.tertiary)
        assertEquals(neoDarkSpec.colors.textPrimary, neoDark.onTertiary)
        assertEquals(neoDarkSpec.colors.borderSubtle, neoDark.outline)
        assertEquals(neoDarkSpec.colors.borderStrong, neoDark.outlineVariant)
        assertEquals(neoDarkSpec.colors.onError, neoDark.onError)

        val neoLightSpec = NeoBrutalistSpec.resolve(dark = false)
        val neoLight = ColorSchemeResolver.resolve(neoLightSpec)
        assertEquals(neoLightSpec.colors.accent, neoLight.primary)
        assertEquals(neoLightSpec.colors.textPrimary, neoLight.onTertiary)
        assertEquals(neoLightSpec.colors.surfaceRaised, neoLight.surface)

        val tonalSpec = TonalSpec.resolve(dark = true)
        assertEquals(
            TonalColorScheme.resolve(tonalSpec).primary,
            ColorSchemeResolver.resolve(tonalSpec).primary,
        )
        assertEquals(
            TonalColorScheme.resolve(tonalSpec).onTertiary,
            ColorSchemeResolver.resolve(tonalSpec).onTertiary,
        )
    }

    private fun wcagContrastRatio(
        first: Color,
        second: Color,
    ): Double {
        val lighter = maxOf(wcagRelativeLuminance(first), wcagRelativeLuminance(second))
        val darker = minOf(wcagRelativeLuminance(first), wcagRelativeLuminance(second))
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun wcagRelativeLuminance(color: Color): Double {
        fun linearize(channel: Float): Double =
            if (channel <= 0.03928f) {
                channel / 12.92
            } else {
                ((channel + 0.055) / 1.055).pow(2.4)
            }
        return 0.2126 * linearize(color.red) +
            0.7152 * linearize(color.green) +
            0.0722 * linearize(color.blue)
    }

    @Test
    fun colorMode_resolvesDarkFromSystemOnlyInSystemMode() {
        assertTrue(EnclaveColorMode.System.resolveDark(isSystemDark = true))
        assertFalse(EnclaveColorMode.System.resolveDark(isSystemDark = false))
        assertTrue(EnclaveColorMode.Dark.resolveDark(isSystemDark = false))
        assertFalse(EnclaveColorMode.Light.resolveDark(isSystemDark = true))
    }
}
