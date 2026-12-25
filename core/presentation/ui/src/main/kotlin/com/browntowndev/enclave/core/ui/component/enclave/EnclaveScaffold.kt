package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.GlassChromePadding
import com.browntowndev.enclave.core.ui.theme.rememberGlassHazeState
import dev.chrisbanes.haze.hazeSource

/** Default snackbar host shared by both scaffold wrappers below. */
private val DefaultSnackbarHost: @Composable (SnackbarHostState) -> Unit =
    { SnackbarHost(hostState = it) }

/**
 * Material3 [Scaffold] wrapper (ENC-421): the container comes from the spec
 * (`EnclaveThemeAccessor.colors.surfaceBase`), never from MaterialTheme, so
 * screens cannot drift onto Material color roles. [contentWindowInsets]
 * defaults to [ScaffoldDefaults.contentWindowInsets]; the tab preset below
 * pins its own insets instead of weakening this default.
 */
// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun EnclaveScaffold(
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    snackbarHostState: SnackbarHostState? = null,
    snackbarHost: @Composable (SnackbarHostState) -> Unit = DefaultSnackbarHost,
    contentWindowInsets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
    containerColor: Color = EnclaveThemeAccessor.colors.surfaceBase,
    modifier: Modifier = Modifier,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier,
        containerColor = containerColor,
        contentColor = EnclaveThemeAccessor.colors.textPrimary,
        topBar = topBar,
        bottomBar = bottomBar,
        snackbarHost = {
            if (snackbarHostState != null) {
                snackbarHost(snackbarHostState)
            }
        },
        contentWindowInsets = contentWindowInsets,
        content = content,
    )
}

/**
 * Scaffold for screens hosted edge-to-edge with no shell reserving insets
 * (there is no Enclave app shell/tab host yet; Studio is the pilot).
 *
 * - **`contentWindowInsets` is always `WindowInsets(0)`** — the caller owns
 *   inset handling; screens must not consume insets again or a double-gap
 *   appears.
 * - Wraps content in a `Column` that applies only `top` / `bottom` from the
 *   scaffold's `PaddingValues` (resolves to the top-bar height only, since
 *   insets are zeroed) plus [horizontalPadding] (default 12.dp).
 * - With `overlayTopBar` the top padding is skipped: content scrolls under a
 *   glass top bar and the screen pads its own scrollable by the clearance.
 *   The content lambda receives a [GlassChromePadding] whose `top` is the
 *   scaffold's MEASURED `paddingValues.calculateTopPadding()` in overlay
 *   mode (the bar's own status-bars padding and natural content height at
 *   any font scale — ENC-421 Chomp F1), and `(active=false, top=0.dp)`
 *   whenever glass is inactive.
 *
 * Glass seam: the overlay request only takes effect while a shared glass
 * state is active ([rememberGlassHazeState] non-null — host-provided via
 * [com.browntowndev.enclave.core.ui.theme.LocalEnclaveHazeState], Tonal
 * family). The shared `hazeSource` is applied to the CONTENT side only, so
 * the `topBar` (a Scaffold slot sibling, outside the source subtree) blurs
 * the content scrolling beneath it. A bar inside its own source subtree has
 * nothing behind it to blur; the seam keeps exactly that from happening.
 * Solid bars pass `overlayTopBar = false` and stay in-flow.
 * `overlayBottomBar` (ENC-441) is the bottom mirror: the same source seam
 * with the measured clearance handed over as `GlassChromePadding.bottom`.
 *
 * Usage:
 * ```kotlin
 * EnclaveTabScaffold(topBar = { … }) { chrome ->
 *     // ColumnScope — no inset/padding boilerplate needed
 * }
 * ```
 */
// ENC-943 (LongParameterList, 10 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun EnclaveTabScaffold(
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    snackbarHostState: SnackbarHostState? = null,
    snackbarHost: @Composable (SnackbarHostState) -> Unit = DefaultSnackbarHost,
    horizontalPadding: Dp = 12.dp,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    overlayTopBar: Boolean = false,
    overlayBottomBar: Boolean = false,
    contentBackgroundColor: Color = EnclaveThemeAccessor.colors.surfaceBase,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.(GlassChromePadding) -> Unit,
) {
    val overlayStates = rememberTabOverlayStates(overlayTopBar = overlayTopBar, overlayBottomBar = overlayBottomBar)
    // When hazeSource paints contentBackgroundColor inside the column, keep
    // the outer Scaffold transparent to avoid a redundant full-screen fill.
    EnclaveScaffold(
        modifier = modifier.fillMaxSize(),
        topBar = topBar,
        bottomBar = bottomBar,
        snackbarHostState = snackbarHostState,
        snackbarHost = snackbarHost,
        contentWindowInsets = WindowInsets(0),
        containerColor = if (overlayStates.sourceState != null) Color.Transparent else contentBackgroundColor,
    ) { paddingValues ->
        // Overlay mode: content flows UNDER the top bar so the glass has
        // something to blur; the screen's own scrollable then owns the top
        // clearance as content padding. The source lives on this content
        // column only — the topBar slot stays outside the source subtree.
        val chrome = tabChromePadding(paddingValues = paddingValues, overlayStates = overlayStates)
        Column(
            modifier =
                tabColumnModifier(
                    paddingValues = paddingValues,
                    overlayStates = overlayStates,
                    horizontalPadding = horizontalPadding,
                    surfaceColor = contentBackgroundColor,
                ),
            verticalArrangement = verticalArrangement,
            horizontalAlignment = horizontalAlignment,
        ) {
            content(chrome)
        }
    }
}

private class TabOverlayStates(
    val overlay: Boolean,
    val overlayBottom: Boolean,
    val sourceState: dev.chrisbanes.haze.HazeState?,
)

@Composable
private fun rememberTabOverlayStates(
    overlayTopBar: Boolean,
    overlayBottomBar: Boolean,
): TabOverlayStates {
    // The overlay request is honored only under an active shared glass state;
    // a screen asking for overlay outside a glass host (previews, Neo, routes
    // without a host) keeps the in-flow bar instead of a transparent one
    // with no source. The local keeps the state non-null past the check so
    // the source modifier below needs no assertion.
    val overlayState = if (overlayTopBar) rememberGlassHazeState() else null
    val overlay = overlayState != null
    // Bottom mirror (ENC-441): a glazed bottom bar overlays the content the
    // same way, so the content column is the shared haze source for either
    // overlay and skips the in-flow bottom padding while handing the screen
    // the measured bar height as chrome.bottom clearance.
    val overlayBottomState = if (overlayBottomBar) rememberGlassHazeState() else null
    val overlayBottom = overlayBottomState != null
    val sourceState = overlayState ?: overlayBottomState
    return TabOverlayStates(overlay = overlay, overlayBottom = overlayBottom, sourceState = sourceState)
}

private fun tabChromePadding(
    paddingValues: PaddingValues,
    overlayStates: TabOverlayStates,
): GlassChromePadding =
    GlassChromePadding(
        active = overlayStates.overlay || overlayStates.overlayBottom,
        top = if (overlayStates.overlay) paddingValues.calculateTopPadding() else 0.dp,
        bottom = if (overlayStates.overlayBottom) paddingValues.calculateBottomPadding() else 0.dp,
    )

private fun tabColumnModifier(
    paddingValues: PaddingValues,
    overlayStates: TabOverlayStates,
    horizontalPadding: Dp,
    surfaceColor: Color,
): Modifier {
    val topPadding = if (overlayStates.overlay) 0.dp else paddingValues.calculateTopPadding()
    val bottomPadding = if (overlayStates.overlayBottom) 0.dp else paddingValues.calculateBottomPadding()
    val sourceState = overlayStates.sourceState
    // Paint surfaceBase INSIDE hazeSource so Haze's capture layer is fully
    // opaque: GlassStyleResolver leaves HazeBlurStyle.backgroundColor
    // transparent (so fullscreen media keeps its own stage color), and
    // blurring text over a transparent layer drops alpha below 1.0, letting
    // crisp unblurred content bleed through the glazed bar (ENC-1054).
    return Modifier
        .fillMaxSize()
        .then(
            if (sourceState != null) {
                Modifier
                    .hazeSource(state = sourceState)
                    .background(surfaceColor)
            } else {
                Modifier
            },
        )
        .padding(
            top = topPadding,
            bottom = bottomPadding,
        )
        .padding(horizontal = horizontalPadding)
}
