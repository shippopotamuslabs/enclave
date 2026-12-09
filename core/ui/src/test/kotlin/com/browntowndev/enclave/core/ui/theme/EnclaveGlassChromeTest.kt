package com.browntowndev.enclave.core.ui.theme

import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Pins the ENC-421 glass clearance formulas: the top clearance is the
 * status-bar inset PLUS the bar height (plus any declared bottom-slot
 * height), and the dock clearance is the bottom bar height PLUS the
 * navigation-bar inset. Robolectric goldens run with zero insets and cannot
 * catch an omitted inset, so the formulas are pinned here (after Stratum
 * STR-155/STR-159/STR-162).
 */
class EnclaveGlassChromeTest {

    @Test
    fun glassChrome_heightsArePinned() {
        assertEquals(64.dp, EnclaveGlassChrome.topBarHeight)
        assertEquals(80.dp, EnclaveGlassChrome.bottomBarHeight)
    }

    @Test
    fun topClearance_addsStatusInsetToBarHeight() {
        assertEquals(EnclaveGlassChrome.topBarHeight, EnclaveGlassChrome.topClearance(0.dp))
        assertEquals(
            EnclaveGlassChrome.topBarHeight + 24.dp,
            EnclaveGlassChrome.topClearance(24.dp),
        )
        assertEquals(
            EnclaveGlassChrome.topBarHeight + 35.dp,
            EnclaveGlassChrome.topClearance(35.dp),
        )
    }

    @Test
    fun topClearance_addsDeclaredBottomSlotHeight() {
        assertEquals(
            EnclaveGlassChrome.topBarHeight + 20.dp,
            EnclaveGlassChrome.topClearance(0.dp, bottomSlotHeight = 20.dp),
        )
        assertEquals(
            EnclaveGlassChrome.topBarHeight + 24.dp + 49.dp,
            EnclaveGlassChrome.topClearance(24.dp, bottomSlotHeight = 49.dp),
        )
    }

    @Test
    fun dockClearance_addsNavigationInsetToBarHeight() {
        assertEquals(EnclaveGlassChrome.bottomBarHeight, EnclaveGlassChrome.dockClearance(0.dp))
        assertEquals(
            EnclaveGlassChrome.bottomBarHeight + 28.dp,
            EnclaveGlassChrome.dockClearance(28.dp),
        )
        assertEquals(
            EnclaveGlassChrome.bottomBarHeight + 48.dp,
            EnclaveGlassChrome.dockClearance(48.dp),
        )
    }
}
