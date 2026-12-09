package com.browntowndev.enclave.core.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class EnclaveShapesSpecTest {
    @Test
    fun tonalScaleCorners_matchShippopotamusShapeScaleBothModes() {
        for (dark in listOf(true, false)) {
            val shapes = TonalSpec.resolve(dark = dark).shapes
            assertEquals(ShippopotamusShapeScale.extraSmall, shapes.extraSmallCorner)
            assertEquals(ShippopotamusShapeScale.small, shapes.smallCorner)
            assertEquals(ShippopotamusShapeScale.medium, shapes.mediumCorner)
            assertEquals(ShippopotamusShapeScale.large, shapes.largeCorner)
            assertEquals(ShippopotamusShapeScale.extraLarge, shapes.extraLargeCorner)
        }
    }

    @Test
    fun neoScaleCorners_allEqualNeoCornerRadiusBothModes() {
        for (dark in listOf(true, false)) {
            val shapes = NeoBrutalistSpec.resolve(dark = dark).shapes
            assertEquals(EnclaveNeoTokens.cornerRadius, shapes.extraSmallCorner)
            assertEquals(EnclaveNeoTokens.cornerRadius, shapes.smallCorner)
            assertEquals(EnclaveNeoTokens.cornerRadius, shapes.mediumCorner)
            assertEquals(EnclaveNeoTokens.cornerRadius, shapes.largeCorner)
            assertEquals(EnclaveNeoTokens.cornerRadius, shapes.extraLargeCorner)
        }
    }

    @Test
    fun panelButtonChipConsistentWithScaleBothFamiliesBothModes() {
        for (dark in listOf(true, false)) {
            val tonal = TonalSpec.resolve(dark = dark).shapes
            assertEquals(tonal.mediumCorner, tonal.panelCorner)
            assertEquals(RoundedCornerShape(tonal.mediumCorner), tonal.panel)
            assertEquals(RoundedCornerShape(tonal.mediumCorner), tonal.button)
            assertEquals(tonal.smallCorner, tonal.chipCorner)
            assertEquals(RoundedCornerShape(tonal.smallCorner), tonal.chip)

            val neo = NeoBrutalistSpec.resolve(dark = dark).shapes
            assertEquals(neo.mediumCorner, neo.panelCorner)
            assertEquals(RoundedCornerShape(neo.mediumCorner), neo.panel)
            assertEquals(RoundedCornerShape(neo.mediumCorner), neo.button)
            assertEquals(neo.smallCorner, neo.chipCorner)
            assertEquals(RoundedCornerShape(neo.smallCorner), neo.chip)
            assertEquals(EnclaveNeoTokens.cornerRadius, neo.panelCorner)
            assertEquals(EnclaveNeoTokens.cornerRadius, neo.chipCorner)
            assertEquals(EnclaveNeoTokens.borderWidth, neo.borderWidth)
        }
    }

    @Test
    fun shapeResolver_tonalRolesMatchGospelScale() {
        val shapes = ShapeResolver.resolve(TonalSpec.resolve(dark = true))
        assertEquals(RoundedCornerShape(ShippopotamusShapeScale.extraSmall), shapes.extraSmall)
        assertEquals(RoundedCornerShape(ShippopotamusShapeScale.small), shapes.small)
        assertEquals(RoundedCornerShape(ShippopotamusShapeScale.medium), shapes.medium)
        assertEquals(RoundedCornerShape(ShippopotamusShapeScale.large), shapes.large)
        assertEquals(RoundedCornerShape(ShippopotamusShapeScale.extraLarge), shapes.extraLarge)
        // Gospel values pinned independently of the token object.
        assertEquals(RoundedCornerShape(4.dp), shapes.extraSmall)
        assertEquals(RoundedCornerShape(28.dp), shapes.extraLarge)
    }

    @Test
    fun shapeResolver_neoRolesUnifiedAtCornerRadius() {
        for (dark in listOf(true, false)) {
            val shapes = ShapeResolver.resolve(NeoBrutalistSpec.resolve(dark = dark))
            val expected = RoundedCornerShape(EnclaveNeoTokens.cornerRadius)
            assertEquals(expected, shapes.extraSmall)
            assertEquals(expected, shapes.small)
            assertEquals(expected, shapes.medium)
            assertEquals(expected, shapes.large)
            assertEquals(expected, shapes.extraLarge)
        }
    }

    @Test
    fun shapeResolver_rolesMatchSpecCornersBothFamilies() {
        for (spec in listOf(TonalSpec.resolve(dark = false), NeoBrutalistSpec.resolve(dark = true))) {
            val shapes = ShapeResolver.resolve(spec)
            assertEquals(RoundedCornerShape(spec.shapes.extraSmallCorner), shapes.extraSmall)
            assertEquals(RoundedCornerShape(spec.shapes.smallCorner), shapes.small)
            assertEquals(RoundedCornerShape(spec.shapes.mediumCorner), shapes.medium)
            assertEquals(RoundedCornerShape(spec.shapes.largeCorner), shapes.large)
            assertEquals(RoundedCornerShape(spec.shapes.extraLargeCorner), shapes.extraLarge)
        }
    }

    @Test
    fun tonalSurfacePolicy_borderlessDefaultOutlinedOneDpBorderSubtle() {
        val dark = TonalSpec.resolve(dark = true)
        val light = TonalSpec.resolve(dark = false)
        for (spec in listOf(dark, light)) {
            assertEquals(0.dp, spec.surfacePolicy.defaultBorderWidth)
            assertEquals(1.dp, spec.surfacePolicy.outlinedBorderWidth)
            // Outlined color tier: spec borderSubtle (outlineVariant role).
            assertEquals(ShippopotamusPalette.BorderDefault, dark.colors.borderSubtle)
            assertEquals(ShippopotamusPaletteLight.BorderDefault, light.colors.borderSubtle)
        }
    }

    @Test
    fun neoSurfacePolicy_defaultAndOutlinedEqualSpecBorderWidth() {
        for (dark in listOf(true, false)) {
            val spec = NeoBrutalistSpec.resolve(dark = dark)
            assertEquals(spec.shapes.borderWidth, spec.surfacePolicy.defaultBorderWidth)
            assertEquals(spec.shapes.borderWidth, spec.surfacePolicy.outlinedBorderWidth)
            assertEquals(EnclaveNeoTokens.borderWidth, spec.surfacePolicy.defaultBorderWidth)
        }
    }
}
