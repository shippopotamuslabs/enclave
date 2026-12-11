package com.browntowndev.enclave.core.ui.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveAppBarChrome
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.component.enclave.enclaveGlassBarColor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * Pins the ENC-421 glass host-activation contract, as amended by Chomp
 * round 1 (F1 measured clearance): glass applies if and only if a shared
 * HazeState is provided (via [EnclaveGlassHost]) AND the family enables it
 * (`EnclaveThemeAccessor.glass.enabled`) — [rememberGlassHazeState] is the
 * single gate. In overlay mode `EnclaveTabScaffold` hands content a
 * [GlassChromePadding] whose `top` is the scaffold's MEASURED top-bar
 * height (`paddingValues.calculateTopPadding()`), so a two-line bar gets
 * more clearance than any fixed bar-height formula would give. Inactive
 * (Neo, or no host) the chrome is `(active=false, top=0.dp)` and the
 * scaffold lays the bar out in-flow instead. The same matrix pins the
 * ENC-426 bar color: transparent only while the gate is active (Tonal
 * with a host), the caller's solid color otherwise (ENC-622).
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

    private val solidSentinel = Color(0xFF123456)

    private data class Observed(
        val chrome: GlassChromePadding,
        val measuredBarHeight: Dp,
        val measuredBottomHeight: Dp,
        val barColor: Color,
    )

    private class Holder {
        var chrome: GlassChromePadding = GlassChromePadding(active = false, top = 0.dp)
        var measuredBarHeight: Dp = 0.dp
        var measuredBottomHeight: Dp = 0.dp
        var barColor: Color = Color.Unspecified
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    @DisplayName("overlay clearance equals the measured two-line bar height only for Tonal with a host")
    fun hostFamilyMatrix() {
        lateinit var result: Triple<Observed, Observed, Observed>
        runComposeUiTest {
            var family by mutableStateOf(EnclaveThemeId.Tonal)
            var provideHost by mutableStateOf(true)
            val holder = Holder()
            setContent {
                EnclaveTheme(themeFamily = family, darkTheme = true) {
                    if (provideHost) {
                        EnclaveGlassHost {
                            observeScaffold(holder)
                        }
                    } else {
                        observeScaffold(holder)
                    }
                }
            }
            val tonalHost =
                Observed(
                    chrome = holder.chrome,
                    measuredBarHeight = holder.measuredBarHeight,
                    measuredBottomHeight = holder.measuredBottomHeight,
                    barColor = holder.barColor,
                )
            family = EnclaveThemeId.NeoBrutalist
            waitForIdle()
            val neoHost =
                Observed(
                    chrome = holder.chrome,
                    measuredBarHeight = holder.measuredBarHeight,
                    measuredBottomHeight = holder.measuredBottomHeight,
                    barColor = holder.barColor,
                )
            family = EnclaveThemeId.Tonal
            provideHost = false
            waitForIdle()
            val tonalNoHost =
                Observed(
                    chrome = holder.chrome,
                    measuredBarHeight = holder.measuredBarHeight,
                    measuredBottomHeight = holder.measuredBottomHeight,
                    barColor = holder.barColor,
                )
            result = Triple(tonalHost, neoHost, tonalNoHost)
        }
        val (tonalHost, neoHost, tonalNoHost) = result

        assertTrue(tonalHost.chrome.active, "Tonal with a host must activate glass overlay")
        assertEquals(
            tonalHost.measuredBarHeight,
            tonalHost.chrome.top,
            "Overlay top clearance must equal the measured bar height",
        )
        assertTrue(
            tonalHost.chrome.top > 64.dp,
            "Two-line bar clearance (${tonalHost.chrome.top}) must exceed the old 64.dp formula",
        )

        assertFalse(neoHost.chrome.active, "Neo with a host must stay solid under the carve-out")
        assertEquals(0.dp, neoHost.chrome.top, "Neo top clearance must be zero")

        assertFalse(tonalNoHost.chrome.active, "Tonal without a host must stay solid")
        assertEquals(0.dp, tonalNoHost.chrome.top, "No-host top clearance must be zero")

        // ENC-426/ENC-622: the glazed bar face is transparent only while
        // the shared gate is active; every opaque case keeps the solid.
        assertEquals(Color.Transparent, tonalHost.barColor, "Active glass gate must clear the bar face")
        assertEquals(solidSentinel, neoHost.barColor, "Neo carve-out must keep the solid bar face")
        assertEquals(solidSentinel, tonalNoHost.barColor, "No-host case must keep the solid bar face")

        // ENC-441 bottom mirror: same measured-clearance contract for the
        // glazed bottom bar (48.dp bar in the observed scaffold below).
        assertEquals(
            tonalHost.measuredBottomHeight,
            tonalHost.chrome.bottom,
            "Overlay bottom clearance must equal the measured bottom bar height",
        )
        assertEquals(48.dp, tonalHost.chrome.bottom, "Bottom clearance must be the 48.dp bar")
        assertEquals(0.dp, neoHost.chrome.bottom, "Neo bottom clearance must be zero")
        assertEquals(0.dp, tonalNoHost.chrome.bottom, "No-host bottom clearance must be zero")
    }

    @Composable
    private fun observeScaffold(holder: Holder) {
        val density = LocalDensity.current
        Box(modifier = Modifier.width(360.dp).height(640.dp)) {
            EnclaveTabScaffold(
                topBar = {
                    Box(
                        modifier =
                            Modifier.onSizeChanged { size ->
                                holder.measuredBarHeight = with(density) { size.height.toDp() }
                            },
                    ) {
                        EnclaveAppBarChrome {
                            Column {
                                Text(
                                    text = "Glass Bar",
                                    style = MaterialTheme.typography.titleLarge,
                                )
                                Text(
                                    text = "Subtitle",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                },
                overlayTopBar = true,
                overlayBottomBar = true,
                bottomBar = {
                    Box(
                        modifier =
                            Modifier
                                .height(48.dp)
                                .onSizeChanged { size ->
                                    holder.measuredBottomHeight = with(density) { size.height.toDp() }
                                },
                    )
                },
                horizontalPadding = 0.dp,
            ) { chrome ->
                holder.chrome = chrome
                holder.barColor = enclaveGlassBarColor(solidSentinel)
                Box(modifier = Modifier.fillMaxSize())
            }
        }
    }
}
