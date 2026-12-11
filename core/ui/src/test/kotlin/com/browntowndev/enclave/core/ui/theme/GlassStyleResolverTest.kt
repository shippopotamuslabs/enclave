package com.browntowndev.enclave.core.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-138/ENC-622: the resolver is the only Haze style construction site.
 *
 * Haze 2.2 styles are opaque replayable leaves that compare by identity and
 * expose no readable properties, so the pre-2.2 structural-equality
 * assertion (resolver output equals a locally rebuilt style) cannot be
 * reused. These tests instead pin the resolver's OUTPUT SEMANTICS at every
 * point that does not require reading the opaque leaf:
 *
 * - Identity: each [GlassStyleResolver.resolve] call returns a fresh leaf,
 *   and the top/bottom roles never share one. Production identity stability
 *   comes from `remember(style)` in `enclaveGlassEffect`, not from the
 *   resolver caching an instance.
 * - Gate on (Tonal): both modes enable glass with the gospel-derived
 *   per-role values the resolver maps field-for-field (tint, blur radius,
 *   noise), so the spec side of the mapping cannot drift.
 * - Gate off / opaque fallback (Neo): glass is disabled and both roles are
 *   zeroed, so `rememberGlassHazeState` returns null and bars render their
 *   solid color (`enclaveGlassBarColor`, pinned in
 *   [GlassHostActivationTest] alongside the ENC-421 gate).
 *
 * The leaf-internal mapping (tint as color effect + fallback effect) and
 * the rendered fallback tint/noise remain pinned by the single
 * construction site in [GlassStyleResolver] and by the glass screenshot
 * goldens, which are the only surface that can observe the opaque style.
 */
class GlassStyleResolverTest {
    @Test
    fun resolver_returnsFreshStylePerCall_distinctPerRole() {
        val spec = TonalSpec.resolve(dark = true)

        val firstTop = GlassStyleResolver.resolve(spec.glass.topBar)
        val secondTop = GlassStyleResolver.resolve(spec.glass.topBar)
        val bottom = GlassStyleResolver.resolve(spec.glass.bottomBar)

        assertNotNull(firstTop)
        assertNotSame(firstTop, secondTop)
        assertNotSame(firstTop, bottom)
    }

    @Test
    fun tonalSpec_glassEnabledWithSpecValuesPerRole() {
        for (dark in listOf(true, false)) {
            val spec = TonalSpec.resolve(dark = dark)

            assertTrue(spec.glass.enabled, "Tonal glass must be enabled (dark=$dark)")

            assertEquals(24.dp, spec.glass.topBar.blurRadius)
            assertEquals(spec.colors.surfaceBase.copy(alpha = 0.65f), spec.glass.topBar.tint)
            assertEquals(0.5f, spec.glass.topBar.noiseFactor)

            assertEquals(20.dp, spec.glass.bottomBar.blurRadius)
            assertEquals(spec.colors.surfaceRaised.copy(alpha = 0.75f), spec.glass.bottomBar.tint)
            assertEquals(0.5f, spec.glass.bottomBar.noiseFactor)
        }
    }

    @Test
    fun neoSpec_glassDisabledWithZeroedRoles() {
        for (dark in listOf(true, false)) {
            val spec = NeoBrutalistSpec.resolve(dark = dark)

            assertFalse(spec.glass.enabled, "Neo glass must stay disabled (dark=$dark)")
            assertEquals(
                EnclaveGlassStyle(
                    blurRadius = 0.dp,
                    tint = Color.Transparent,
                    noiseFactor = 0f,
                ),
                spec.glass.topBar,
            )
            assertEquals(spec.glass.topBar, spec.glass.bottomBar)
        }
    }
}
