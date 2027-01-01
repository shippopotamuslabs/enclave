package com.browntowndev.enclave.feature.chat

import androidx.compose.runtime.Composable
import com.browntowndev.enclave.feature.chat.components.CacChangesBottomSheet
import com.browntowndev.enclave.feature.chat.components.CacPrListBottomSheet
import com.browntowndev.enclave.feature.chat.components.CacStepsBottomSheet

/**
 * CAC dock-sheet hosting (ENC-1426/1427/1428): each sheet composes only
 * while visible and access is Live. Rendering lives beside the sheets;
 * this file owns only the visibility gate and action wiring.
 */
@Composable
internal fun CacSheetsIfVisible(
    uiState: ChatUiState,
    cacSessionActions: CacSessionActions,
) {
    CacStepsSheetIfVisible(uiState = uiState, cacSessionActions = cacSessionActions)
    CacChangesSheetIfVisible(uiState = uiState, cacSessionActions = cacSessionActions)
    CacPrSheetIfVisible(uiState = uiState, cacSessionActions = cacSessionActions)
}

@Composable
internal fun CacChangesSheetIfVisible(
    uiState: ChatUiState,
    cacSessionActions: CacSessionActions,
) {
    uiState.cacSession.changesSheet.takeIf { it.visible && uiState.cacSession.access == CacAccessUi.Live }?.let { changes ->
        CacChangesBottomSheet(
            changes = changes,
            onDismiss = cacSessionActions.onChangesSheetDismiss,
            onFileClick = cacSessionActions.onChangesSheetFileClick,
        )
    }
}

@Composable
internal fun CacStepsSheetIfVisible(
    uiState: ChatUiState,
    cacSessionActions: CacSessionActions,
) {
    uiState.cacSession.stepsSheet.takeIf { it.visible && uiState.cacSession.access == CacAccessUi.Live }?.let { steps ->
        CacStepsBottomSheet(
            steps = steps,
            onDismiss = cacSessionActions.onStepsSheetDismiss,
        )
    }
}

@Composable
internal fun CacPrSheetIfVisible(
    uiState: ChatUiState,
    cacSessionActions: CacSessionActions,
) {
    uiState.cacSession.prSheet.takeIf { it.visible && uiState.cacSession.access == CacAccessUi.Live }?.let { prSheet ->
        CacPrListBottomSheet(
            prSheet = prSheet,
            onDismiss = cacSessionActions.onPrSheetDismiss,
            onTabSelected = cacSessionActions.onPrSheetTabSelected,
            onRowClick = cacSessionActions.onPrSheetRowClick,
        )
    }
}
