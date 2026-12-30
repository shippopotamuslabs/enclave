package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionCard
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

enum class StudioOverrideKind {
    LOCAL,
    API,
    MEDIA_PROVIDER,
}

@Immutable
data class StudioModelOptionUi(
    val id: String,
    val title: String,
    val subtitle: String,
    val kind: StudioOverrideKind,
    val displayName: String,
    /** Fal catalog model id when this row came from the enabled-models picker source (ENC-1315). */
    val falModelId: String? = null,
    /** Blank for Enclave Cloud (Provided) Fal rows; `vaulted:<id>` for BYOK rows. */
    val falCredentialAlias: String = "",
    /** Comma-joined [com.browntowndev.enclave.domain.model.config.MediaTask] names for materialization. */
    val falTasks: String = "",
    /** True when no preset row exists yet and selecting must save one before generation can resolve it. */
    val requiresMaterialization: Boolean = false,
)

@Immutable
data class StudioCapablePresetsUi(
    val localAssets: List<StudioModelOptionUi> = emptyList(),
    val apiAssets: List<StudioModelOptionUi> = emptyList(),
    val mediaAssets: List<StudioModelOptionUi> = emptyList(),
) {
    val isEmpty: Boolean
        get() = localAssets.isEmpty() && apiAssets.isEmpty() && mediaAssets.isEmpty()

    companion object {
        val EMPTY = StudioCapablePresetsUi()
    }
}

/** The two top-level views swapped by the slide [androidx.compose.animation.AnimatedContent]. */
enum class StudioSheetView {
    Settings,
    ModelPicker,
}

// ENC-943 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun ModelPickerPane(
    assets: StudioCapablePresetsUi,
    selectedId: String?,
    modelTypeLabel: String?,
    onStageSelection: (StudioModelOptionUi) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
    ) {
        if (assets.isEmpty) {
            ModelPickerEmpty(modelTypeLabel = modelTypeLabel)
        } else {
            ModelPickerSection(
                title = "On-Device",
                options = assets.localAssets,
                selectedId = selectedId,
                onStageSelection = onStageSelection,
            )
            ModelPickerSection(
                title = "API",
                options = assets.apiAssets,
                selectedId = selectedId,
                onStageSelection = onStageSelection,
            )
            ModelPickerSection(
                title = "Providers",
                options = assets.mediaAssets,
                selectedId = selectedId,
                onStageSelection = onStageSelection,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            EnclaveSecondaryButton(
                text = "Cancel",
                onClick = onCancel,
                modifier = Modifier.weight(1f),
            )
            EnclavePrimaryButton(
                text = "Confirm",
                onClick = onConfirm,
                enabled = selectedId != null,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(modifier = Modifier.height(32.dp))
    }
}

@Composable
private fun ModelPickerEmpty(modelTypeLabel: String?) {
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "No models available for ${modelTypeLabel ?: "this type"}.",
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ModelPickerSection(
    title: String,
    options: List<StudioModelOptionUi>,
    selectedId: String?,
    onStageSelection: (StudioModelOptionUi) -> Unit,
) {
    if (options.isNotEmpty()) {
        EnclaveSectionHeader(text = title)
        Spacer(modifier = Modifier.height(8.dp))
        options.forEach { option ->
            ModelPickerRow(option, selectedId, onStageSelection)
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun ModelPickerRow(
    option: StudioModelOptionUi,
    selectedId: String?,
    onStageSelection: (StudioModelOptionUi) -> Unit,
) {
    EnclaveSelectionCard(
        title = option.title,
        subtitle = option.subtitle,
        isSelected = option.id == selectedId,
        onClick = { onStageSelection(option) },
        modifier = Modifier.padding(vertical = 4.dp),
    )
}
