package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.GlassChromePadding
import com.browntowndev.enclave.core.ui.theme.rememberGlassChromePadding
import com.browntowndev.enclave.core.ui.theme.rememberGlassHazeState
import dev.chrisbanes.haze.hazeSource

/**
 * Material3 [Scaffold] wrapper (ENC-421): the container comes from the spec
 * (`EnclaveThemeAccessor.colors.surfaceBase`), never from MaterialTheme, so
 * screens cannot drift onto Material color roles. [contentWindowInsets]
 * defaults to [ScaffoldDefaults.contentWindowInsets]; the tab/detail presets
 * below pin their own insets presets instead of weakening this default.
 */
@Composable
fun EnclaveScaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    snackbarHostState: SnackbarHostState? = null,
    contentWindowInsets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier,
        containerColor = EnclaveThemeAccessor.colors.surfaceBase,
        contentColor = EnclaveThemeAccessor.colors.textPrimary,
        topBar = topBar,
        bottomBar = bottomBar,
        snackbarHost = {
            if (snackbarHostState != null) {
                SnackbarHost(hostState = snackbarHostState)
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
 *   appears. Detail routes use [EnclaveDetailScaffold] instead, which wraps
 *   this scaffold with the detail insets preset rather than weakening this
 *   invariant.
 * - Wraps content in a `Column` that applies only `top` / `bottom` from the
 *   scaffold's `PaddingValues` (resolves to the top-bar height only, since
 *   insets are zeroed) plus [horizontalPadding] (default 12.dp).
 * - With `overlayTopBar` the top padding is skipped: content scrolls under a
 *   glass top bar and the screen pads its own scrollable by the clearance.
 *
 * Glass seam: the overlay request only takes effect while a shared glass
 * state is active ([rememberGlassHazeState] non-null — host-provided via
 * [com.browntowndev.enclave.core.ui.theme.LocalEnclaveHazeState], Tonal
 * family). The shared `hazeSource` is applied to the CONTENT side only, so
 * the `topBar` (a Scaffold slot sibling, outside the source subtree) blurs
 * the content scrolling beneath it. A bar inside its own source subtree has
 * nothing behind it to blur; the seam keeps exactly that from happening.
 * Solid bars pass `overlayTopBar = false` and stay in-flow.
 *
 * Structure (Stratum's discipline): the public contract keeps insets always
 * `WindowInsets(0)`; the internal overload below exists for exactly one
 * sanctioned caller in this module — [EnclaveDetailScaffold], the detail
 * preset — so the exception stays named and local instead of becoming a
 * generic pass-through every call site can reach for.
 *
 * Usage:
 * ```kotlin
 * EnclaveTabScaffold(topBar = { … }) {
 *     // ColumnScope — no inset/padding boilerplate needed
 * }
 * ```
 */
@Composable
fun EnclaveTabScaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    snackbarHostState: SnackbarHostState? = null,
    horizontalPadding: Dp = 12.dp,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    overlayTopBar: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    EnclaveTabScaffold(
        modifier = modifier,
        topBar = topBar,
        bottomBar = bottomBar,
        snackbarHostState = snackbarHostState,
        horizontalPadding = horizontalPadding,
        verticalArrangement = verticalArrangement,
        horizontalAlignment = horizontalAlignment,
        overlayTopBar = overlayTopBar,
        contentWindowInsets = WindowInsets(0),
        content = content,
    )
}

@Composable
internal fun EnclaveTabScaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    snackbarHostState: SnackbarHostState? = null,
    horizontalPadding: Dp = 12.dp,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    overlayTopBar: Boolean = false,
    contentWindowInsets: WindowInsets = WindowInsets(0),
    content: @Composable ColumnScope.() -> Unit,
) {
    // The overlay request is honored only under an active shared glass state;
    // a screen asking for overlay outside a glass host (previews, Neo, detail
    // routes without a host) keeps the in-flow bar instead of a transparent
    // one with no source. The local keeps the state non-null past the check
    // so the source modifier below needs no assertion.
    val overlayState = if (overlayTopBar) rememberGlassHazeState() else null
    val overlay = overlayState != null
    EnclaveScaffold(
        modifier = modifier.fillMaxSize(),
        topBar = topBar,
        bottomBar = bottomBar,
        snackbarHostState = snackbarHostState,
        contentWindowInsets = contentWindowInsets,
    ) { paddingValues ->
        // Overlay mode: content flows UNDER the top bar so the glass has
        // something to blur; the screen's own scrollable then owns the top
        // clearance as content padding. The source lives on this content
        // column only — the topBar slot stays outside the source subtree.
        val topPadding = if (overlay) 0.dp else paddingValues.calculateTopPadding()
        val bottomPadding = paddingValues.calculateBottomPadding()
        val colModifier = Modifier
            .fillMaxSize()
            .then(if (overlayState != null) Modifier.hazeSource(state = overlayState) else Modifier)
            .padding(
                top = topPadding,
                bottom = bottomPadding,
            )
            .padding(horizontal = horizontalPadding)
        Column(
            modifier = colModifier,
            verticalArrangement = verticalArrangement,
            horizontalAlignment = horizontalAlignment,
            content = content,
        )
    }
}

/**
 * The detail-route preset of the glass seam (ENC-421, after Stratum's detail
 * scaffold): [EnclaveTabScaffold] with the geometry every detail screen
 * outside a host-providing shell shares, kept in exactly one place:
 *
 * - **Detail insets** — `EnclaveScaffold`'s default minus the navigation
 *   bars, passed through the internal overload. Solid mode therefore keeps
 *   the classic in-flow geometry; overlay mode owns the top inset through
 *   the clearance formula instead. The tab scaffold's public invariant
 *   (`WindowInsets(0)`) is untouched — this preset is the one named exception.
 * - **No horizontal padding** — detail screens own their content padding.
 * - **Overlay wired** — `overlayTopBar` follows the glass host's presence,
 *   and the [GlassChromePadding] snapshot is handed to the content so each
 *   screen applies the top clearance where its own geometry puts it.
 *   `chrome.top` is 0 whenever glass is inactive, so solid layouts need no
 *   branching.
 * - **Bottom-slot bars** — a top bar `bottom` slot grows the bar past the
 *   canonical height; a screen whose bar carries a bottom slot declares its
 *   height via [topBarBottomSlotHeight]; the slot composable pins that same
 *   height by construction, keeping the clearance a pure formula.
 */
@Composable
fun EnclaveDetailScaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    snackbarHostState: SnackbarHostState? = null,
    topBarBottomSlotHeight: Dp = 0.dp,
    content: @Composable ColumnScope.(GlassChromePadding) -> Unit,
) {
    val chrome = rememberGlassChromePadding(topBarBottomSlotHeight)
    EnclaveTabScaffold(
        modifier = modifier,
        topBar = topBar,
        bottomBar = bottomBar,
        snackbarHostState = snackbarHostState,
        horizontalPadding = 0.dp,
        overlayTopBar = chrome.active,
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets.exclude(WindowInsets.navigationBars),
    ) {
        content(chrome)
    }
}
