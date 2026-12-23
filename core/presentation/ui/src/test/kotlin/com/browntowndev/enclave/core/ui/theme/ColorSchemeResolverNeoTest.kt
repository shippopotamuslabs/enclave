package com.browntowndev.enclave.core.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Characterization pin for the shared Neo mapping in [ColorSchemeResolver]
 * (ENC-942): every explicit role, the primary-tracked `surfaceTint`, and the
 * mode-default roles the Neo mapping leaves unspecified must match the
 * pre-dedupe dark/light factory calls role for role.
 */
class ColorSchemeResolverNeoTest {
    @Test
    fun neoDarkMatchesExplicitFactoryCall() {
        val spec = NeoBrutalistSpec.resolve(dark = true)
        val colors = spec.colors
        val expected =
            darkColorScheme(
                primary = colors.accent,
                onPrimary = colors.onAccent,
                primaryContainer = colors.surfaceSunken,
                onPrimaryContainer = colors.accent,
                secondary = colors.textMuted,
                onSecondary = colors.textPrimary,
                tertiary = colors.accentMuted,
                onTertiary = colors.textPrimary,
                background = colors.surfaceBase,
                onBackground = colors.textPrimary,
                surface = colors.surfaceRaised,
                onSurface = colors.textPrimary,
                surfaceVariant = colors.surfaceSunken,
                onSurfaceVariant = colors.textMuted,
                outline = colors.borderSubtle,
                outlineVariant = colors.borderStrong,
                error = colors.error,
                onError = colors.onError,
            )

        assertSchemeEquals(expected, ColorSchemeResolver.resolve(spec))
    }

    @Test
    fun neoLightMatchesExplicitFactoryCall() {
        val spec = NeoBrutalistSpec.resolve(dark = false)
        val colors = spec.colors
        val expected =
            lightColorScheme(
                primary = colors.accent,
                onPrimary = colors.onAccent,
                primaryContainer = colors.surfaceSunken,
                onPrimaryContainer = colors.accent,
                secondary = colors.textMuted,
                onSecondary = colors.textPrimary,
                tertiary = colors.accentMuted,
                onTertiary = colors.textPrimary,
                background = colors.surfaceBase,
                onBackground = colors.textPrimary,
                surface = colors.surfaceRaised,
                onSurface = colors.textPrimary,
                surfaceVariant = colors.surfaceSunken,
                onSurfaceVariant = colors.textMuted,
                outline = colors.borderSubtle,
                outlineVariant = colors.borderStrong,
                error = colors.error,
                onError = colors.onError,
            )

        assertSchemeEquals(expected, ColorSchemeResolver.resolve(spec))
    }

    private fun assertSchemeEquals(
        expected: ColorScheme,
        actual: ColorScheme,
    ) {
        assertEquals(expected.primary, actual.primary, "primary")
        assertEquals(expected.onPrimary, actual.onPrimary, "onPrimary")
        assertEquals(expected.primaryContainer, actual.primaryContainer, "primaryContainer")
        assertEquals(expected.onPrimaryContainer, actual.onPrimaryContainer, "onPrimaryContainer")
        assertEquals(expected.inversePrimary, actual.inversePrimary, "inversePrimary")
        assertEquals(expected.secondary, actual.secondary, "secondary")
        assertEquals(expected.onSecondary, actual.onSecondary, "onSecondary")
        assertEquals(expected.secondaryContainer, actual.secondaryContainer, "secondaryContainer")
        assertEquals(expected.onSecondaryContainer, actual.onSecondaryContainer, "onSecondaryContainer")
        assertEquals(expected.tertiary, actual.tertiary, "tertiary")
        assertEquals(expected.onTertiary, actual.onTertiary, "onTertiary")
        assertEquals(expected.tertiaryContainer, actual.tertiaryContainer, "tertiaryContainer")
        assertEquals(expected.onTertiaryContainer, actual.onTertiaryContainer, "onTertiaryContainer")
        assertEquals(expected.background, actual.background, "background")
        assertEquals(expected.onBackground, actual.onBackground, "onBackground")
        assertEquals(expected.surface, actual.surface, "surface")
        assertEquals(expected.onSurface, actual.onSurface, "onSurface")
        assertEquals(expected.surfaceVariant, actual.surfaceVariant, "surfaceVariant")
        assertEquals(expected.onSurfaceVariant, actual.onSurfaceVariant, "onSurfaceVariant")
        assertEquals(expected.surfaceTint, actual.surfaceTint, "surfaceTint")
        assertEquals(expected.inverseSurface, actual.inverseSurface, "inverseSurface")
        assertEquals(expected.inverseOnSurface, actual.inverseOnSurface, "inverseOnSurface")
        assertEquals(expected.error, actual.error, "error")
        assertEquals(expected.onError, actual.onError, "onError")
        assertEquals(expected.errorContainer, actual.errorContainer, "errorContainer")
        assertEquals(expected.onErrorContainer, actual.onErrorContainer, "onErrorContainer")
        assertEquals(expected.outline, actual.outline, "outline")
        assertEquals(expected.outlineVariant, actual.outlineVariant, "outlineVariant")
        assertEquals(expected.scrim, actual.scrim, "scrim")
        assertEquals(expected.surfaceBright, actual.surfaceBright, "surfaceBright")
        assertEquals(expected.surfaceDim, actual.surfaceDim, "surfaceDim")
        assertEquals(expected.surfaceContainerLowest, actual.surfaceContainerLowest, "surfaceContainerLowest")
        assertEquals(expected.surfaceContainerLow, actual.surfaceContainerLow, "surfaceContainerLow")
        assertEquals(expected.surfaceContainer, actual.surfaceContainer, "surfaceContainer")
        assertEquals(expected.surfaceContainerHigh, actual.surfaceContainerHigh, "surfaceContainerHigh")
        assertEquals(expected.surfaceContainerHighest, actual.surfaceContainerHighest, "surfaceContainerHighest")
        assertEquals(expected.primaryFixed, actual.primaryFixed, "primaryFixed")
        assertEquals(expected.primaryFixedDim, actual.primaryFixedDim, "primaryFixedDim")
        assertEquals(expected.onPrimaryFixed, actual.onPrimaryFixed, "onPrimaryFixed")
        assertEquals(expected.onPrimaryFixedVariant, actual.onPrimaryFixedVariant, "onPrimaryFixedVariant")
        assertEquals(expected.secondaryFixed, actual.secondaryFixed, "secondaryFixed")
        assertEquals(expected.secondaryFixedDim, actual.secondaryFixedDim, "secondaryFixedDim")
        assertEquals(expected.onSecondaryFixed, actual.onSecondaryFixed, "onSecondaryFixed")
        assertEquals(expected.onSecondaryFixedVariant, actual.onSecondaryFixedVariant, "onSecondaryFixedVariant")
        assertEquals(expected.tertiaryFixed, actual.tertiaryFixed, "tertiaryFixed")
        assertEquals(expected.tertiaryFixedDim, actual.tertiaryFixedDim, "tertiaryFixedDim")
        assertEquals(expected.onTertiaryFixed, actual.onTertiaryFixed, "onTertiaryFixed")
        assertEquals(expected.onTertiaryFixedVariant, actual.onTertiaryFixedVariant, "onTertiaryFixedVariant")
    }
}
