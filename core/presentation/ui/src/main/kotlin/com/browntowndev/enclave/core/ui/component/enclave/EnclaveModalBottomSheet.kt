package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.sheet.JumpFreeModalBottomSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import kotlinx.coroutines.launch

/**
 * Settings-style modal bottom sheet with family-shaped spec chrome
 * (ENC-443): shape, container color, drag handle, and scrim all read from
 * the spec.
 *
 * Scrim decision (ENC-443): [BottomSheetDefaults.ScrimColor] is passed
 * explicitly rather than carried as a new `EnclaveColors` role. In
 * Material 3 1.5.0 it resolves to `colorScheme.scrim` at 32% opacity
 * (`ScrimTokens`), and the bridge `colorScheme` is itself derived from the
 * spec (`ColorSchemeResolver` / `TonalColorScheme`, where the Tonal scrim
 * slot is the Gospel `BgScrim` token and the Neo branches keep the M3
 * baseline black the Neo sheets already rendered). Passing it explicitly
 * keeps the sheet scrim bridge-fed — hence spec-fed for Tonal — with zero
 * visual change in either family; a dedicated spec role would only restate
 * the bridge slot.
 */
// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnclaveModalBottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    tonalElevation: Dp = Dp.Hairline,
    dragHandle: @Composable (() -> Unit)? = { EnclaveSheetDragHandle() },
    sheetShape: androidx.compose.ui.graphics.Shape? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val spec = EnclaveThemeAccessor.spec
    JumpFreeModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        shape = sheetShape ?: spec.shapes.sheetShape,
        containerColor = spec.colors.surfaceRaised,
        tonalElevation = tonalElevation,
        // Bridge-fed scrim: see the class-level decision note above.
        scrimColor = BottomSheetDefaults.ScrimColor,
        dragHandle = dragHandle,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding)
                    .padding(bottom = 24.dp),
            content = content,
        )
    }
}

/**
 * Family-shaped drag handle (ENC-443): Material's 32.dp x 4.dp handle
 * primitive fed by spec values — shape from the spec's `shapes` bundle
 * (`sheetHandleShape`: Tonal pill, Neo square) and color from the spec's
 * `textMuted` role. `textMuted` is the bridge `onSurfaceVariant` value in
 * all four family/mode combos, so the handle color is unchanged from the
 * former Material default; `borderStrong` was rejected for Neo dark,
 * where it sits almost invisibly on `surfaceRaised`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EnclaveSheetDragHandle() {
    val spec = EnclaveThemeAccessor.spec
    BottomSheetDefaults.DragHandle(
        width = 32.dp,
        height = 4.dp,
        shape = spec.shapes.sheetHandleShape,
        color = spec.colors.textMuted,
    )
}

/**
 * The sheets' hide-then-dismiss action (ENC-793): returns a function
 * that hides [sheetState] and then dismisses the sheet, launched in the
 * composition's coroutine scope.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberHideSheet(
    sheetState: SheetState,
    onDismiss: () -> Unit,
): () -> Unit {
    val scope = rememberCoroutineScope()
    return remember(sheetState, onDismiss) {
        {
            scope.launch {
                sheetState.hide()
                onDismiss()
            }
        }
    }
}

/**
 * The sheets' hide-then-navigate action (ENC-793): returns a function
 * that hides [sheetState], runs the caller's navigation, then dismisses
 * the sheet — the sequence five provider sheets each hand-rolled as a
 * local `hideAndNavigate` val.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberHideAndNavigate(
    sheetState: SheetState,
    onDismiss: () -> Unit,
): (() -> Unit) -> Unit {
    val scope = rememberCoroutineScope()
    return remember(sheetState, onDismiss) {
        { onNavigate: () -> Unit ->
            scope.launch {
                sheetState.hide()
                onNavigate()
                onDismiss()
            }
        }
    }
}
