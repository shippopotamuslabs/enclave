package com.browntowndev.enclave.feature.studio.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveNavRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.studio.ModelPickerPane
import com.browntowndev.enclave.feature.studio.StudioGenerationSettingsUi
import com.browntowndev.enclave.feature.studio.StudioMediaTypeUi
import com.browntowndev.enclave.feature.studio.StudioModelOptionUi
import com.browntowndev.enclave.feature.studio.StudioSheetView
import com.browntowndev.enclave.feature.studio.StudioTemplateUi
import com.browntowndev.enclave.feature.studio.StudioUiState

// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun SettingRow(
    label: String,
    subLabel: String = "",
    stacked: Boolean = false,
    controlFullWidth: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val useStacked = stacked || controlFullWidth
    val layoutModifier =
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)

    if (useStacked) {
        Column(
            modifier = layoutModifier,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column {
                Text(text = label, style = EnclaveThemeAccessor.spec.typography.titleMedium)
                if (subLabel.isNotEmpty()) {
                    Text(
                        text = subLabel,
                        style = EnclaveThemeAccessor.spec.typography.bodySmall,
                        color = EnclaveThemeAccessor.colors.textMuted,
                    )
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                content()
            }
        }
    } else {
        Row(
            modifier = layoutModifier,
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f, fill = false)) {
                Text(text = label, style = EnclaveThemeAccessor.spec.typography.titleMedium)
                if (subLabel.isNotEmpty()) {
                    Text(
                        text = subLabel,
                        style = EnclaveThemeAccessor.spec.typography.bodySmall,
                        color = EnclaveThemeAccessor.colors.textMuted,
                    )
                }
            }
            Spacer(modifier = Modifier.width(16.dp))
            Box(contentAlignment = Alignment.CenterEnd) {
                content()
            }
        }
    }
}

// ENC-943 (LongParameterList, 11 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioOptionsBottomSheet(
    state: StudioUiState,
    onDismiss: () -> Unit,
    onUpdateSettings: (StudioGenerationSettingsUi) -> Unit,
    onContinualModeChange: (Boolean) -> Unit,
    onMediaTypeChange: (StudioMediaTypeUi) -> Unit,
    onTemplateSelected: (StudioTemplateUi) -> Unit,
    onOpenModelPicker: () -> Unit = {},
    onStageModelSelection: (StudioModelOptionUi) -> Unit = {},
    onConfirmModelSelection: () -> Unit = {},
    onCancelModelPicker: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    EnclaveModalBottomSheet(
        modifier = modifier,
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        StudioOptionsSheetContent(
            state = state,
            onDismiss = onDismiss,
            onUpdateSettings = onUpdateSettings,
            onContinualModeChange = onContinualModeChange,
            onMediaTypeChange = onMediaTypeChange,
            onTemplateSelected = onTemplateSelected,
            onOpenModelPicker = onOpenModelPicker,
            onStageModelSelection = onStageModelSelection,
            onConfirmModelSelection = onConfirmModelSelection,
            onCancelModelPicker = onCancelModelPicker,
        )
    }
}

@Composable
fun PillSelector(
    selected: String,
    options: List<String>,
    onSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedIndex = options.indexOf(selected).coerceAtLeast(0)
    EnclaveSegmentedControl(
        options = options,
        selectedIndex = selectedIndex,
        onOptionSelected = { index -> onSelected(options[index]) },
        modifier = modifier,
    )
}

// ENC-943 (LongParameterList, 11 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun StudioOptionsSheetContent(
    state: StudioUiState,
    onDismiss: () -> Unit,
    onUpdateSettings: (StudioGenerationSettingsUi) -> Unit,
    onContinualModeChange: (Boolean) -> Unit,
    onMediaTypeChange: (StudioMediaTypeUi) -> Unit,
    onTemplateSelected: (StudioTemplateUi) -> Unit,
    onOpenModelPicker: () -> Unit = {},
    onStageModelSelection: (StudioModelOptionUi) -> Unit = {},
    onConfirmModelSelection: () -> Unit = {},
    onCancelModelPicker: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val sheetView = if (state.isModelPickerVisible) StudioSheetView.ModelPicker else StudioSheetView.Settings
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        horizontalAlignment = Alignment.Start,
    ) {
        EnclaveSheetHeader(
            title = "Studio Settings",
            onDismiss = onDismiss,
        )

        EnclaveNavRow(
            title = state.activeModelDisplayName ?: "Default",
            subtitle = state.resolvedModelTypeLabel,
            onClick = onOpenModelPicker,
            modifier = Modifier.padding(horizontal = 8.dp),
            showChevron = false,
        )

        Spacer(modifier = Modifier.height(8.dp))

        AnimatedContent(
            targetState = sheetView,
            transitionSpec = {
                if (targetState == StudioSheetView.ModelPicker) {
                    // Settings out to the left, picker in from the right.
                    (slideInHorizontally { it } togetherWith slideOutHorizontally { -it })
                } else {
                    // Picker out to the right, settings in from the left.
                    (slideInHorizontally { -it } togetherWith slideOutHorizontally { it })
                } using SizeTransform(clip = false)
            },
            contentKey = { it },
            label = "studioSheetView",
        ) { view ->
            when (view) {
                StudioSheetView.Settings ->
                    SettingsPane(
                        state = state,
                        onUpdateSettings = onUpdateSettings,
                        onContinualModeChange = onContinualModeChange,
                        onMediaTypeChange = onMediaTypeChange,
                        onTemplateSelected = onTemplateSelected,
                    )
                StudioSheetView.ModelPicker ->
                    ModelPickerPane(
                        assets = state.modelPickerAssets,
                        selectedId = state.selectedModelIdInPicker,
                        modelTypeLabel = state.resolvedModelTypeLabel,
                        onStageSelection = onStageModelSelection,
                        onConfirm = onConfirmModelSelection,
                        onCancel = onCancelModelPicker,
                    )
            }
        }

        Spacer(modifier = Modifier.height(32.dp))
    }
}
