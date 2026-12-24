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
    fun panelConsistentWithMediumCornerBothModes() {
        for (dark in listOf(true, false)) {
            val tonal = TonalSpec.resolve(dark = dark).shapes
            assertEquals(ShippopotamusShapeScale.medium, tonal.mediumCorner)
            assertEquals(RoundedCornerShape(tonal.mediumCorner), tonal.panel)
            assertEquals(RoundedCornerShape(ShippopotamusShapeScale.medium), tonal.panel)
        }
    }

    @Test
    fun segmentedCorner_pillTokenBothModes() {
        // ENC-1052: pill ratified as the Tonal default; the segmented
        // control reads this one spec value (track), with the segment
        // at this value minus the 4dp track padding.
        for (dark in listOf(true, false)) {
            assertEquals(
                ShippopotamusButtonPillCorner,
                TonalSpec.resolve(dark = dark).shapes.segmentedCorner,
            )
            assertEquals(100.dp, TonalSpec.resolve(dark = dark).shapes.segmentedCorner)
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
    fun shapeResolver_rolesMatchSpecCornersBothModes() {
        for (spec in listOf(TonalSpec.resolve(dark = false), TonalSpec.resolve(dark = true))) {
            val shapes = ShapeResolver.resolve(spec)
            assertEquals(RoundedCornerShape(spec.shapes.extraSmallCorner), shapes.extraSmall)
            assertEquals(RoundedCornerShape(spec.shapes.smallCorner), shapes.small)
            assertEquals(RoundedCornerShape(spec.shapes.mediumCorner), shapes.medium)
            assertEquals(RoundedCornerShape(spec.shapes.largeCorner), shapes.large)
            assertEquals(RoundedCornerShape(spec.shapes.extraLargeCorner), shapes.extraLarge)
        }
    }

    @Test
    fun tonalButtonPress_squareRestPressedAndScaleMatchTokensBothModes() {
        // ENC-137/ENC-1052: pill ratified and wired for the segmented
        // control; the button press corners themselves stay square here.
        for (dark in listOf(true, false)) {
            val shapes = TonalSpec.resolve(dark = dark).shapes
            assertEquals(ShippopotamusShapeScale.medium, shapes.buttonRestCorner)
            assertEquals(ShippopotamusShapeScale.medium, shapes.buttonPressedCorner)
            assertEquals(12.dp, shapes.buttonRestCorner)
            assertEquals(12.dp, shapes.buttonPressedCorner)
            assertEquals(
                RoundedCornerShape(ShippopotamusShapeScale.medium),
                RoundedCornerShape(shapes.buttonPressedCorner),
            )
            assertEquals(ShippopotamusButtonPressedScale, shapes.buttonPressScale, 0.001f)
            assertEquals(0.96f, shapes.buttonPressScale, 0.001f)
        }
    }

    @Test
    fun lockedChatShapes_holdLockedValuesBothModes() {
        // ENC-419 locked §2/§3 shapes, carried unchanged (ENC-1050).
        val expectedUserBubble =
            RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomEnd = 3.dp,
                bottomStart = 16.dp,
            )
        val expectedInputBar =
            RoundedCornerShape(
                topStart = 4.dp,
                topEnd = 4.dp,
                bottomStart = 0.dp,
                bottomEnd = 0.dp,
            )
        val expectedThumbnailCorner = RoundedCornerShape(6.dp)
        // ENC-420: pill clip and icon-tile metric, locked values.
        val expectedPillShape = RoundedCornerShape(50)
        for (dark in listOf(true, false)) {
            for (spec in listOf(TonalSpec.resolve(dark = dark))) {
                assertEquals(expectedUserBubble, spec.shapes.userBubbleShape)
                assertEquals(expectedInputBar, spec.shapes.inputBarShape)
                assertEquals(expectedThumbnailCorner, spec.shapes.thumbnailCorner)
                assertEquals(expectedPillShape, spec.shapes.pillShape)
                assertEquals(40.dp, spec.iconTileSize)
            }
        }
    }

    @Test
    fun promptHeaderShape_squareTopExtraSmallBottomBothModes() {
        // ENC-782: PromptHeaderDivider's former literal, as a theme token.
        val expected =
            RoundedCornerShape(
                topStart = 0.dp,
                topEnd = 0.dp,
                bottomStart = 4.dp,
                bottomEnd = 4.dp,
            )
        for (dark in listOf(true, false)) {
            for (spec in listOf(TonalSpec.resolve(dark = dark))) {
                assertEquals(expected, spec.shapes.promptHeaderShape)
                assertEquals(
                    RoundedCornerShape(
                        topStart = 0.dp,
                        topEnd = 0.dp,
                        bottomStart = spec.shapes.extraSmallCorner,
                        bottomEnd = spec.shapes.extraSmallCorner,
                    ),
                    spec.shapes.promptHeaderShape,
                )
            }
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

}
