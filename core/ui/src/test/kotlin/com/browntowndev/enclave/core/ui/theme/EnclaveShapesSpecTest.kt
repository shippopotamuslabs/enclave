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
    fun panelConsistentWithMediumCornerBothFamiliesBothModes() {
        for (dark in listOf(true, false)) {
            val tonal = TonalSpec.resolve(dark = dark).shapes
            assertEquals(ShippopotamusShapeScale.medium, tonal.mediumCorner)
            assertEquals(RoundedCornerShape(tonal.mediumCorner), tonal.panel)
            assertEquals(RoundedCornerShape(ShippopotamusShapeScale.medium), tonal.panel)

            val neo = NeoBrutalistSpec.resolve(dark = dark).shapes
            assertEquals(EnclaveNeoTokens.cornerRadius, neo.mediumCorner)
            assertEquals(RoundedCornerShape(neo.mediumCorner), neo.panel)
            assertEquals(RoundedCornerShape(EnclaveNeoTokens.cornerRadius), neo.panel)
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
    fun tonalButtonCorners_pillPressedAndScaleMatchTokensBothModes() {
        // ENC-137: Tonal adopts the FULL PILL default per the ENC-416 goal
        // directive (UI_DESIGN_SPEC §8.6/§1.4.5); pressed morph lands at 12.dp.
        for (dark in listOf(true, false)) {
            val shapes = TonalSpec.resolve(dark = dark).shapes
            assertEquals(ShippopotamusButtonPillCorner, shapes.buttonCorner)
            assertEquals(100.dp, shapes.buttonCorner)
            assertEquals(ShippopotamusShapeScale.medium, shapes.pressedButtonCorner)
            assertEquals(12.dp, shapes.pressedButtonCorner)
            assertEquals(
                RoundedCornerShape(ShippopotamusShapeScale.medium),
                RoundedCornerShape(shapes.pressedButtonCorner),
            )
            assertEquals(ShippopotamusButtonPressedScale, shapes.buttonPressScale, 0.001f)
            assertEquals(0.96f, shapes.buttonPressScale, 0.001f)
        }
    }

    @Test
    fun neoButtonCorners_equalCornerRadiusAndNoPressScaleBothModes() {
        // ENC-137: Neo geometry unchanged — no morph, no press scale.
        for (dark in listOf(true, false)) {
            val shapes = NeoBrutalistSpec.resolve(dark = dark).shapes
            assertEquals(EnclaveNeoTokens.cornerRadius, shapes.buttonCorner)
            assertEquals(EnclaveNeoTokens.cornerRadius, shapes.pressedButtonCorner)
            assertEquals(1.0f, shapes.buttonPressScale, 0.001f)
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
    fun neoSurfacePolicy_defaultAndOutlinedEqualNeoBorderWidth() {
        for (dark in listOf(true, false)) {
            val spec = NeoBrutalistSpec.resolve(dark = dark)
            assertEquals(EnclaveNeoTokens.borderWidth, spec.surfacePolicy.defaultBorderWidth)
            assertEquals(EnclaveNeoTokens.borderWidth, spec.surfacePolicy.outlinedBorderWidth)
        }
    }
}
