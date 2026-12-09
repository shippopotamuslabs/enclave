package com.browntowndev.enclave.core.ui.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Canonical glass chrome heights (ENC-421, Glass Bars Gospel §8.7): content hosted under glass pads its ends by these. */
object EnclaveGlassChrome {
    val topBarHeight: Dp = 64.dp
    val bottomBarHeight: Dp = 80.dp

    /**
     * Top clearance for content scrolling under a glass top bar: the
     * status-bar inset the bar spans PLUS the bar's own height. Clearing only
     * [topBarHeight] lets content slide up under the bar by exactly the inset,
     * colliding with the title and eating taps (Stratum STR-155 field report,
     * carried into ENC-421). Pure function so the formula is unit-pinned:
     * Robolectric goldens run with zero insets and cannot catch an omission here.
     *
     * A top-bar `bottom` slot grows the bar beyond [topBarHeight]; the slot's
     * height is declared by the owning screen as [bottomSlotHeight] and pinned
     * by construction at the slot (a fixed height on the slot composable), so
     * the clearance stays a pure, unit-pinned formula rather than a layout
     * measurement goldens cannot observe (Stratum STR-159).
     */
    fun topClearance(
        statusBarTop: Dp,
        bottomSlotHeight: Dp = 0.dp,
    ): Dp = statusBarTop + topBarHeight + bottomSlotHeight

    /**
     * The glass bottom clearance: the FULL nav footprint — the bar's own
     * height PLUS the system navigation-bar inset the bar spans. It is the
     * bottom clearance screens pad scrollables by (`GlassChromePadding.bottom`).
     * Stratum STR-162's first dock formula (bar height minus a spacing token,
     * inset omitted) left content behind the bar on device; goldens cannot
     * catch that (Robolectric runs with zero insets), so the formula is pinned
     * here (same reasoning as [topClearance]).
     */
    fun dockClearance(navigationBarBottom: Dp): Dp = bottomBarHeight + navigationBarBottom
}
