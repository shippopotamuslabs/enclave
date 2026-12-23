package com.browntowndev.enclave.feature.studio.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveNavRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.studio.ModelPickerPane
import com.browntowndev.enclave.feature.studio.StudioAspectRatioUi
import com.browntowndev.enclave.feature.studio.StudioGenerationSettingsUi
import com.browntowndev.enclave.feature.studio.StudioImageSettingsUi
import com.browntowndev.enclave.feature.studio.StudioMediaTypeUi
import com.browntowndev.enclave.feature.studio.StudioModelOptionUi
import com.browntowndev.enclave.feature.studio.StudioSheetView
import com.browntowndev.enclave.feature.studio.StudioTemplateUi
import com.browntowndev.enclave.feature.studio.StudioUiState
import com.browntowndev.enclave.feature.studio.StudioVideoSettingsUi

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

private fun aspectRatioValue(ratio: StudioAspectRatioUi): Float =
    when (ratio) {
        StudioAspectRatioUi.ONE_ONE -> 1f
        StudioAspectRatioUi.THREE_FOUR -> 3f / 4f
        StudioAspectRatioUi.FOUR_THREE -> 4f / 3f
        StudioAspectRatioUi.NINE_SIXTEEN -> 9f / 16f
        StudioAspectRatioUi.SIXTEEN_NINE -> 16f / 9f
        StudioAspectRatioUi.TWO_THREE -> 2f / 3f
        StudioAspectRatioUi.THREE_TWO -> 3f / 2f
        StudioAspectRatioUi.TWENTY_ONE_NINE -> 21f / 9f
        StudioAspectRatioUi.FIVE_FOUR -> 5f / 4f
    }

@Composable
fun AspectRatioSelector(
    selected: StudioAspectRatioUi,
    options: List<StudioAspectRatioUi>,
    onSelected: (StudioAspectRatioUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { ratio ->
            AspectRatioOption(
                ratio = ratio,
                isSelected = selected == ratio,
                onSelected = onSelected,
            )
        }
    }
}

@Composable
private fun aspectRatioFill(isSelected: Boolean): Color =
    if (isSelected) {
        EnclaveThemeAccessor.colors.textPrimary
    } else {
        EnclaveThemeAccessor.colors.textMuted.copy(alpha = 0.3f)
    }

private fun aspectRatioBorderWidth(isSelected: Boolean): androidx.compose.ui.unit.Dp =
    if (isSelected) 2.dp else 0.dp

@Composable
private fun aspectRatioBorderColor(isSelected: Boolean): Color =
    if (isSelected) EnclaveThemeAccessor.colors.accent else Color.Transparent

@Composable
private fun aspectRatioLabelColor(isSelected: Boolean): Color =
    if (isSelected) {
        EnclaveThemeAccessor.colors.textPrimary
    } else {
        EnclaveThemeAccessor.colors.textMuted
    }

private fun aspectRatioLabelWeight(isSelected: Boolean): FontWeight =
    if (isSelected) FontWeight.Bold else FontWeight.Normal

@Composable
private fun AspectRatioOption(
    ratio: StudioAspectRatioUi,
    isSelected: Boolean,
    onSelected: (StudioAspectRatioUi) -> Unit,
) {
    val ratioValue = aspectRatioValue(ratio)
    Column(
        modifier =
            Modifier
                .clickable { onSelected(ratio) }
                .width(IntrinsicSize.Min),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .height(48.dp)
                    .width(48.dp * ratioValue.coerceAtLeast(0.5f).coerceAtMost(2f))
                    .clip(EnclaveThemeAccessor.shapes.panel)
                    .background(
                        color = aspectRatioFill(isSelected),
                    ).border(
                        width = aspectRatioBorderWidth(isSelected),
                        color = aspectRatioBorderColor(isSelected),
                        shape = EnclaveThemeAccessor.shapes.thumbnailCorner,
                    ),
        )
        Text(
            text = ratio.ratio,
            style = EnclaveThemeAccessor.spec.typography.labelSmall,
            color = aspectRatioLabelColor(isSelected),
            fontWeight = aspectRatioLabelWeight(isSelected),
        )
    }
}
