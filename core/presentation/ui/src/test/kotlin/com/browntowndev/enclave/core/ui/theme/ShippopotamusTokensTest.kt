package com.browntowndev.enclave.core.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.pow

/**
 * Guards the Shippopotamus gospel token definitions (contracts/UI_DESIGN_SPEC.md §8,
 * ENC-87) against drift and typos: these values are canonical across Shippopotamus apps.
 */
class ShippopotamusTokensTest {
    @Test
    fun palette_backgroundsBordersAndTextMatchGospel() {
        assertEquals(Color(0xFF0D0E11), ShippopotamusPalette.BgBase)
        assertEquals(Color(0xFF111216), ShippopotamusPalette.BgSubtle)
        assertEquals(Color(0xFF181A20), ShippopotamusPalette.Surface1)
        assertEquals(Color(0xFF1F222A), ShippopotamusPalette.Surface2)
        assertEquals(Color(0xFF272A33), ShippopotamusPalette.Surface3)
        assertEquals(Color(0xFF2A2E39), ShippopotamusPalette.BorderDefault)
        assertEquals(Color(0xFF343A48), ShippopotamusPalette.BorderStrong)
        assertEquals(Color(0xFF20222E), ShippopotamusPalette.BorderSubtle)
        assertEquals(Color(0xFFEDEEF0), ShippopotamusPalette.TextPrimary)
        assertEquals(Color(0xFFC5C7DD), ShippopotamusPalette.TextHigh)
        assertEquals(Color(0xFFA1A5B0), ShippopotamusPalette.TextSecondary)
        assertEquals(Color(0xFF858994), ShippopotamusPalette.TextTertiary)
        assertEquals(Color(0xFF6E7280), ShippopotamusPalette.TextFaint)
    }

    @Test
    fun palette_accentFamilyAndSemanticsMatchGospel() {
        assertEquals(Color(0xFF7A7CFF), ShippopotamusPalette.Accent)
        assertEquals(Color(0xFF8D8FFF), ShippopotamusPalette.AccentHover)
        assertEquals(Color(0xFF5F62B9), ShippopotamusPalette.AccentActive)
        assertEquals(Color(0xFF4B4EBF), ShippopotamusPalette.AccentBorderSubtle)
        assertEquals(Color(0xFF3B3BAA), ShippopotamusPalette.AccentDeep)
        assertEquals(Color(0xFF7DBE8C), ShippopotamusPalette.Success)
        assertEquals(Color(0xFFD9B07A), ShippopotamusPalette.Warning)
        assertEquals(Color(0xFFE07A7A), ShippopotamusPalette.Danger)
        assertEquals(Color(0xFF7BB5D6), ShippopotamusPalette.Info)
    }

    @Test
    fun palette_alphaTokensCarryGospelAlphas() {
        assertEquals(0.15f, ShippopotamusPalette.AccentMutedBg.alpha, 0.01f)
        assertEquals(0.40f, ShippopotamusPalette.FocusRing.alpha, 0.01f)
        assertEquals(0.80f, ShippopotamusPalette.BgScrim.alpha, 0.01f)
        assertEquals(ShippopotamusPalette.Accent, ShippopotamusPalette.AccentMutedBg.copy(alpha = 1f))
        assertEquals(ShippopotamusPalette.BgBase, ShippopotamusPalette.BgScrim.copy(alpha = 1f))
        assertEquals(ShippopotamusPalette.Surface2, ShippopotamusPalette.SurfaceOverlay.copy(alpha = 1f))
    }

    @Test
    fun paletteLight_backgroundsBordersAndTextMatchGospel() {
        assertEquals(Color(0xFFF4F4F8), ShippopotamusPaletteLight.BgBase)
        assertEquals(Color(0xFFECECF1), ShippopotamusPaletteLight.BgSubtle)
        assertEquals(Color(0xFFFFFFFF), ShippopotamusPaletteLight.Surface1)
        assertEquals(Color(0xFFEFEFF4), ShippopotamusPaletteLight.Surface2)
        assertEquals(Color(0xFFFFFFFF), ShippopotamusPaletteLight.Surface3)
        assertEquals(Color(0xFFC6C7D1), ShippopotamusPaletteLight.BorderDefault)
        assertEquals(Color(0xFF83858F), ShippopotamusPaletteLight.BorderStrong)
        assertEquals(Color(0xFFE2E2EA), ShippopotamusPaletteLight.BorderSubtle)
        assertEquals(Color(0xFF1B1C22), ShippopotamusPaletteLight.TextPrimary)
        assertEquals(Color(0xFF2C2E3E), ShippopotamusPaletteLight.TextHigh)
        assertEquals(Color(0xFF494B5C), ShippopotamusPaletteLight.TextSecondary)
        assertEquals(Color(0xFF63667A), ShippopotamusPaletteLight.TextTertiary)
        assertEquals(Color(0xFF83868F), ShippopotamusPaletteLight.TextFaint)
    }

    @Test
    fun paletteLight_accentFamilyAndSemanticsMatchGospel() {
        assertEquals(Color(0xFF5457E8), ShippopotamusPaletteLight.Accent)
        assertEquals(Color(0xFF4849D6), ShippopotamusPaletteLight.AccentHover)
        assertEquals(Color(0xFF3739B8), ShippopotamusPaletteLight.AccentActive)
        assertEquals(Color(0xFF7A7CFF), ShippopotamusPaletteLight.AccentBorderSubtle)
        assertEquals(Color(0xFF2F31A0), ShippopotamusPaletteLight.AccentDeep)
        assertEquals(Color(0xFF2E7D43), ShippopotamusPaletteLight.Success)
        assertEquals(Color(0xFF9C6B10), ShippopotamusPaletteLight.Warning)
        assertEquals(Color(0xFFC02E3A), ShippopotamusPaletteLight.Danger)
        assertEquals(Color(0xFF1F6FB4), ShippopotamusPaletteLight.Info)
    }

    @Test
    fun paletteLight_alphaTokensCarryGospelAlphas() {
        assertEquals(0.12f, ShippopotamusPaletteLight.AccentMutedBg.alpha, 0.01f)
        assertEquals(0.60f, ShippopotamusPaletteLight.FocusRing.alpha, 0.01f)
        assertEquals(0.45f, ShippopotamusPaletteLight.BgScrim.alpha, 0.01f)
        assertEquals(ShippopotamusPaletteLight.Accent, ShippopotamusPaletteLight.AccentMutedBg.copy(alpha = 1f))
        assertEquals(Color(0xFF0D0E11), ShippopotamusPaletteLight.BgScrim.copy(alpha = 1f))
        assertEquals(ShippopotamusPaletteLight.Surface1, ShippopotamusPaletteLight.SurfaceOverlay.copy(alpha = 1f))
    }

    @Test
    fun palette_neverPureBlackOrPureWhite() {
        val opaqueTokens =
            listOf(
                ShippopotamusPalette.BgBase,
                ShippopotamusPalette.BgSubtle,
                ShippopotamusPalette.Surface1,
                ShippopotamusPalette.Surface2,
                ShippopotamusPalette.Surface3,
                ShippopotamusPalette.TextPrimary,
                ShippopotamusPalette.Accent,
            )
        opaqueTokens.forEach { color ->
            assertTrue(color != Color.Black && color != Color.White, "gospel bans pure black/white: $color")
        }
    }

    @Test
    fun spacing_onlyGospelValues() {
        assertEquals(4.dp, ShippopotamusSpacing.s4)
        assertEquals(8.dp, ShippopotamusSpacing.s8)
        assertEquals(12.dp, ShippopotamusSpacing.s12)
        assertEquals(16.dp, ShippopotamusSpacing.s16)
        assertEquals(24.dp, ShippopotamusSpacing.s24)
        assertEquals(32.dp, ShippopotamusSpacing.s32)
        assertEquals(48.dp, ShippopotamusSpacing.s48)
        assertEquals(64.dp, ShippopotamusSpacing.s64)
        assertEquals(600.dp, ShippopotamusSpacing.contentMaxWidthTablet)
    }

    @Test
    fun shapes_scaleMatchesGospel() {
        assertEquals(4.dp, ShippopotamusShapeScale.extraSmall)
        assertEquals(8.dp, ShippopotamusShapeScale.small)
        assertEquals(12.dp, ShippopotamusShapeScale.medium)
        assertEquals(16.dp, ShippopotamusShapeScale.large)
        assertEquals(28.dp, ShippopotamusShapeScale.extraLarge)
        assertEquals(RoundedCornerShape(12.dp), ShippopotamusShapes.medium)
        assertEquals(RoundedCornerShape(28.dp), ShippopotamusShapes.extraLarge)
    }

    @Test
    fun buttonPressMorphTokens_matchButtonShapeGospel() {
        // ENC-137 Chomp round-1: only the consumed Dp/Float tokens remain.
        assertEquals(100.dp, ShippopotamusButtonPillCorner)
    }

    @Test
    fun typography_keyStylesMatchGospel() {
        val titleLarge = ShippopotamusTypography.titleLarge
        assertEquals(FontWeight.SemiBold, titleLarge.fontWeight)
        assertEquals(22.sp, titleLarge.fontSize)
        assertEquals(28.sp, titleLarge.lineHeight)

        val labelLarge = ShippopotamusTypography.labelLarge
        assertEquals(FontWeight.Medium, labelLarge.fontWeight)
        assertEquals(14.sp, labelLarge.fontSize)
        assertEquals(20.sp, labelLarge.lineHeight)

        val bodyLarge = ShippopotamusTypography.bodyLarge
        assertEquals(FontWeight.Normal, bodyLarge.fontWeight)
        assertEquals(16.sp, bodyLarge.fontSize)
        assertEquals(24.sp, bodyLarge.lineHeight)

        val bodySmall = ShippopotamusTypography.bodySmall
        assertEquals(12.sp, bodySmall.fontSize)
        assertEquals(0.15.sp, bodySmall.letterSpacing)

        val displayLarge = ShippopotamusTypography.displayLarge
        assertEquals(57.sp, displayLarge.fontSize)
        assertEquals(64.sp, displayLarge.lineHeight)
        assertEquals((-0.25).sp, displayLarge.letterSpacing)
    }

    /**
     * ENC-1375 gradient waiver (UI_DESIGN_SPEC §3 C17): pin the paywall
     * headline gradient stops and their contrast vs surfaceBase (bg-base)
     * in both modes. Dark stops need 4.5:1 (body-grade); light stops sit
     * on the large bold headline, so 3:1 (large-text floor) applies.
     */
    @Test
    fun paywallGradientStops_matchMockupAndMeetContrastFloors() {
        assertEquals(Color(0xFF7C7CF4), ShippopotamusPalette.AccentGradientStart)
        assertEquals(Color(0xFF9D8CFF), ShippopotamusPalette.AccentGradientEnd)
        assertEquals(Color(0xFF5457E8), ShippopotamusPaletteLight.AccentGradientStart)
        assertEquals(Color(0xFF7C5CFF), ShippopotamusPaletteLight.AccentGradientEnd)

        val darkBase = ShippopotamusPalette.BgBase
        assertTrue(contrastRatio(ShippopotamusPalette.AccentGradientStart, darkBase) >= 4.5)
        assertTrue(contrastRatio(ShippopotamusPalette.AccentGradientEnd, darkBase) >= 4.5)

        val lightBase = ShippopotamusPaletteLight.BgBase
        assertTrue(contrastRatio(ShippopotamusPaletteLight.AccentGradientStart, lightBase) >= 3.0)
        assertTrue(contrastRatio(ShippopotamusPaletteLight.AccentGradientEnd, lightBase) >= 3.0)
    }

    /**
     * ENC-1376 D4: the media override chip pairs textPrimary text on the
     * solid accentMuted fill (the accent check icon beside the badge stays
     * the accent cue). Both palette pairings behind the spec roles must
     * clear 4.5:1 — dark TextPrimary vs AccentDeep, light TextPrimary vs
     * AccentBorderSubtle (the TonalSpec accentMuted mapping).
     */
    @Test
    fun mediaOverrideChipPairing_meetsContrastFloorInBothModes() {
        assertTrue(
            contrastRatio(ShippopotamusPalette.TextPrimary, ShippopotamusPalette.AccentDeep) >= 4.5,
        )
        assertTrue(
            contrastRatio(
                ShippopotamusPaletteLight.TextPrimary,
                ShippopotamusPaletteLight.AccentBorderSubtle,
            ) >= 4.5,
        )
    }

    private fun relativeLuminance(color: Color): Double {
        fun linear(channel: Float): Double =
            if (channel <= 0.04045) {
                (channel / 12.92).toDouble()
            } else {
                ((channel + 0.055) / 1.055).pow(2.4)
            }
        return 0.2126 * linear(color.red) + 0.7152 * linear(color.green) + 0.0722 * linear(color.blue)
    }

    private fun contrastRatio(
        foreground: Color,
        background: Color,
    ): Double {
        val foregroundLuminance = relativeLuminance(foreground)
        val backgroundLuminance = relativeLuminance(background)
        val lighter = maxOf(foregroundLuminance, backgroundLuminance)
        val darker = minOf(foregroundLuminance, backgroundLuminance)
        return (lighter + 0.05) / (darker + 0.05)
    }

    @Test
    fun componentMetrics_matchGospelDefaults() {
        assertEquals(48.dp, ShippopotamusComponentMetrics.minTouchTarget)
        assertEquals(40.dp, ShippopotamusComponentMetrics.buttonHeight)
        assertEquals(56.dp, ShippopotamusComponentMetrics.buttonHeightLarge)
        assertEquals(160.dp, ShippopotamusComponentMetrics.buttonWidthLarge)
        assertEquals(56.dp, ShippopotamusComponentMetrics.textFieldHeight)
        assertEquals(32.dp, ShippopotamusComponentMetrics.chipHeight)
        assertEquals(52.dp, ShippopotamusComponentMetrics.switchTrackWidth)
        assertEquals(32.dp, ShippopotamusComponentMetrics.switchTrackHeight)
        assertEquals(24.dp, ShippopotamusComponentMetrics.switchThumb)
        assertEquals(80.dp, ShippopotamusComponentMetrics.navBarHeight)
        assertEquals(56.dp, ShippopotamusComponentMetrics.listItemOneLineHeight)
        assertEquals(72.dp, ShippopotamusComponentMetrics.listItemTwoLineHeight)
        assertEquals(88.dp, ShippopotamusComponentMetrics.listItemThreeLineHeight)
        assertEquals(0.05f, ShippopotamusComponentMetrics.elevationTintLevel1)
        assertEquals(0.08f, ShippopotamusComponentMetrics.elevationTintLevel3)
        assertEquals(0.11f, ShippopotamusComponentMetrics.elevationTintLevel6)
    }
}
