package com.browntowndev.enclave.core.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * Pins the ENC-421 glass host-activation contract: glass applies if and only
 * if a shared HazeState is provided (via [EnclaveGlassHost]) AND the family
 * enables it (`EnclaveThemeAccessor.glass.enabled`). Screens must not
 * re-derive this — [rememberGlassHazeState] is the single gate, so the
 * overlay request in `EnclaveTabScaffold` and the bar treatments agree by
 * construction.
 *
 * Robolectric runs with zero window insets, so the glass top clearance
 * equals the bar height here; the inset half of the formula is pinned in
 * [EnclaveGlassChromeTest].
 *
 * ONE @Test with sequential recompositions inside a single
 * `runComposeUiTest` block (repo wedge caution: multi-method Compose classes
 * and second environments in the same fork never reach idle — JUnit 5 +
 * RobolectricExtension like `EnclaveThemeTokenActivationTest`).
 */
@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
@Tag("slow")
@DisplayName("Glass host activation")
class GlassHostActivationTest {

    private data class Observed(
        val hazeState: HazeState?,
        val active: Boolean,
        val topPadding: Dp,
        val bottomPadding: Dp,
    )

    @OptIn(ExperimentalTestApi::class)
    @Test
    @DisplayName("host and family matrix activates glass only for Tonal with a host")
    fun hostFamilyMatrix() {
        lateinit var result: Triple<Observed, Observed, Observed>
        runComposeUiTest {
            var family by mutableStateOf(EnclaveThemeId.Tonal)
            var provideHost by mutableStateOf(true)
            lateinit var current: Observed
            setContent {
                EnclaveTheme(themeFamily = family, darkTheme = true) {
                    if (provideHost) {
                        EnclaveGlassHost {
                            current = observeReads()
                        }
                    } else {
                        current = observeReads()
                    }
                }
            }
            val tonalHost = current
            provideHost = false
            waitForIdle()
            val tonalSolid = current
            family = EnclaveThemeId.NeoBrutalist
            provideHost = true
            waitForIdle()
            val neoHost = current
            result = Triple(tonalHost, tonalSolid, neoHost)
        }
        val (tonalHost, tonalSolid, neoHost) = result

        assertNotNull(tonalHost.hazeState, "Tonal with a host must expose a HazeState")
        assertTrue(tonalHost.active, "Tonal with a host state must activate glass")
        assertEquals(
            EnclaveGlassChrome.topBarHeight,
            tonalHost.topPadding,
            "Tonal host top clearance must equal the bar height under zero insets",
        )
        assertEquals(
            EnclaveGlassChrome.bottomBarHeight,
            tonalHost.bottomPadding,
            "Tonal host bottom clearance must equal the nav bar height",
        )

        assertNull(tonalSolid.hazeState, "Tonal without a host must expose no HazeState")
        assertFalse(tonalSolid.active, "Tonal without a host state must stay solid")
        assertEquals(0.dp, tonalSolid.topPadding, "Solid top clearance must be zero")
        assertEquals(0.dp, tonalSolid.bottomPadding, "Solid bottom clearance must be zero")

        assertNull(neoHost.hazeState, "Neo must expose no HazeState under the carve-out")
        assertFalse(neoHost.active, "Neo with a host state must stay solid under the carve-out")
        assertEquals(0.dp, neoHost.topPadding, "Neo top clearance must be zero")
        assertEquals(0.dp, neoHost.bottomPadding, "Neo bottom clearance must be zero")
    }

    @Composable
    private fun observeReads(): Observed {
        val chrome = rememberGlassChromePadding()
        return Observed(
            hazeState = rememberGlassHazeState(),
            active = chrome.active,
            topPadding = chrome.top,
            bottomPadding = chrome.bottom,
        )
    }
}
