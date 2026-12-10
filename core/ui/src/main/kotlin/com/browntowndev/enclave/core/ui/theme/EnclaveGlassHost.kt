package com.browntowndev.enclave.core.ui.theme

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
 * The glass clearance for content hosted under the top chrome, handed to
 * `EnclaveTabScaffold` content by the scaffold itself (ENC-421 Chomp F1).
 *
 * [top] is the MEASURED top-bar height in overlay mode (Material3
 * Scaffold's `paddingValues.calculateTopPadding()` — the bar's own
 * status-bars padding and natural content height at any font scale), not a
 * formula over assumed bar heights. [active] is false and [top] is 0.dp
 * whenever glass does not apply (no host state, Neo carve-out, previews),
 * so solid layouts need no branching: the scaffold applies the in-flow
 * padding itself in that case.
 */
data class GlassChromePadding(
    val active: Boolean,
    val top: Dp,
    /**
     * Measured bottom-bar height in bottom-overlay mode (ENC-441), the
     * mirror of [top]: the scaffold's `calculateBottomPadding()` while a
     * glazed bottom bar overlays the content, else 0.dp (the scaffold then
     * applies the in-flow bottom padding itself).
     */
    val bottom: Dp = 0.dp,
)
