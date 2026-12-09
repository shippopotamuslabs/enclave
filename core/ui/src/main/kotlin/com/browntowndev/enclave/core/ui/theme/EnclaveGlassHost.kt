package com.browntowndev.enclave.core.ui.theme

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState

/**
 * The hosting subtree's shared [HazeState], provided by [EnclaveGlassHost].
 * Null outside a glass host — previews, tests, routes without a host — where
 * chrome renders its solid treatment. Consumers read it through
 * [rememberGlassHazeState], never directly, so the family enablement check
 * lives in exactly one place.
 */
val LocalEnclaveHazeState = staticCompositionLocalOf<HazeState?> { null }

/**
 * The shared glass state for this composition, or null when glass does not
 * apply (no host state, or the Neo carve-out where `EnclaveThemeAccessor.glass.enabled`
 * is false). This is THE canonical glass check — components and screens must
 * not re-derive it.
 */
@Composable
fun rememberGlassHazeState(): HazeState? =
    if (EnclaveThemeAccessor.glass.enabled) LocalEnclaveHazeState.current else null

/**
 * Provides one shared [HazeState] to its subtree via [LocalEnclaveHazeState].
 *
 * Hosting pattern (ENC-421): one host per route subtree (detail routes today,
 * e.g. Studio via `StudioNavGraph`); a future app shell provides one at the
 * root instead. Bars outside the host's source subtree blur content inside
 * it — the bar must sit outside the `hazeSource` subtree (see
 * `EnclaveTabScaffold`'s overlay seam) — and screens never branch on the
 * theme family: the host check plus `glass.enabled` decide, in
 * [rememberGlassHazeState] only.
 */
@Composable
fun EnclaveGlassHost(content: @Composable () -> Unit) {
    val hazeState = rememberHazeState()
    CompositionLocalProvider(LocalEnclaveHazeState provides hazeState) {
        content()
    }
}

/**
 * The glass clearances for content hosted under the chrome, read once so the
 * host-activation gate is subscribed a single time. Screens consume this
 * instead of composing the active/top/bottom reads themselves; the overlay
 * decision itself stays in `EnclaveTabScaffold`, which pairs the bar
 * treatment with its source subtree atomically. All zeros when glass does
 * not apply (no host state, Neo carve-out, previews), so solid layouts need
 * no branching.
 *
 * Both clearances are FULL chrome footprints, symmetric by construction:
 * [top] is the status-bar inset plus the top bar's height
 * ([EnclaveGlassChrome.topClearance]) and [bottom] is the navigation-bar
 * inset plus the bottom bar's height ([EnclaveGlassChrome.dockClearance]) —
 * the space the glass actually occupies, so content padded by either one
 * clears the glass entirely, inset included.
 */
data class GlassChromePadding(
    val active: Boolean,
    val top: Dp,
    val bottom: Dp,
)

/** Single-subscription snapshot of [GlassChromePadding] for this composition. */
@Composable
fun rememberGlassChromePadding(bottomSlotHeight: Dp = 0.dp): GlassChromePadding {
    if (rememberGlassHazeState() == null) {
        return GlassChromePadding(
            active = false,
            top = 0.dp,
            bottom = 0.dp,
        )
    }
    val top =
        EnclaveGlassChrome.topClearance(
            WindowInsets.statusBars
                .asPaddingValues()
                .calculateTopPadding(),
            bottomSlotHeight,
        )
    val bottom =
        EnclaveGlassChrome.dockClearance(
            WindowInsets.navigationBars
                .asPaddingValues()
                .calculateBottomPadding(),
        )
    return GlassChromePadding(
        active = true,
        top = top,
        bottom = bottom,
    )
}
