package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/** Presentation compute choices for the workbench setup form (ENC-814). */
enum class CacComputeOptionUi {
    Small,
    Medium,
    Large,
    Custom,
}

/** Presentation validation errors for the workbench setup form (ENC-814). */
enum class CacEnvironmentFormErrorUi {
    BlankName,
    InvalidRepository,
    BlankSetupScript,
    InvalidCustomCompute,
}

/** Presentation state for the manual CAC environment setup form (ENC-814). */
@Immutable
data class CacEnvironmentSetupFormUiState(
    val name: String = "",
    val setupScript: String = "",
    val computeOption: CacComputeOptionUi = CacComputeOptionUi.Small,
    val customVcpu: String = "",
    val customRamGb: String = "",
    val errors: List<CacEnvironmentFormErrorUi> = emptyList(),
    val isSaving: Boolean = false,
    val saveErrorMessage: String? = null,
)

/** Caller-supplied copy for [CacEnvironmentSetupForm]. */
@Immutable
data class CacEnvironmentSetupFormCopy(
    val title: String,
    val nameLabel: String,
    val setupScriptLabel: String,
    val setupScriptPlaceholder: String,
    val computeLabel: String,
    val computeOptions: List<String>,
    val customVcpuLabel: String,
    val customRamLabel: String,
    val saveAction: String,
    val errorText: (CacEnvironmentFormErrorUi) -> String,
)

/** Grouped callbacks for [CacEnvironmentSetupForm]. */
@Immutable
data class CacEnvironmentSetupFormActions(
    val onNameChange: (String) -> Unit = {},
    val onSetupScriptChange: (String) -> Unit = {},
    val onComputeOptionSelected: (CacComputeOptionUi) -> Unit = {},
    val onCustomVcpuChange: (String) -> Unit = {},
    val onCustomRamGbChange: (String) -> Unit = {},
    val onSave: () -> Unit = {},
)

/**
 * Manual environment setup form (ENC-814): name, setup script, and compute
 * size (preconfigured Small/Medium/Large or Custom CPU/RAM). The repository
 * is chosen separately with [GitHubRepoPicker]; this form only reports the
 * repository validation error the caller maps into [CacEnvironmentFormErrorUi].
 */
@Composable
fun CacEnvironmentSetupForm(
    state: CacEnvironmentSetupFormUiState,
    copy: CacEnvironmentSetupFormCopy,
    actions: CacEnvironmentSetupFormActions,
    modifier: Modifier = Modifier,
) {
    EnclavePanel(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(ShippopotamusSpacing.s16)) {
            Text(
                text = copy.title,
                style = EnclaveThemeAccessor.spec.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
            EnclaveOutlinedTextField(
                value = state.name,
                onValueChange = actions.onNameChange,
                label = { Text(text = copy.nameLabel) },
            )
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
            EnclaveOutlinedTextField(
                value = state.setupScript,
                onValueChange = actions.onSetupScriptChange,
                label = { Text(text = copy.setupScriptLabel) },
                placeholder = { Text(text = copy.setupScriptPlaceholder) },
                singleLine = false,
                minLines = 4,
                maxLines = 8,
            )
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
            Text(
                text = copy.computeLabel,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
            EnclaveSegmentedControl(
                options = copy.computeOptions,
                selectedIndex = state.computeOption.ordinal,
                onOptionSelected = { index ->
                    actions.onComputeOptionSelected(CacComputeOptionUi.entries[index])
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (state.computeOption == CacComputeOptionUi.Custom) {
                Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
                ) {
                    EnclaveOutlinedTextField(
                        value = state.customVcpu,
                        onValueChange = actions.onCustomVcpuChange,
                        modifier = Modifier.weight(1f),
                        label = { Text(text = copy.customVcpuLabel) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    EnclaveOutlinedTextField(
                        value = state.customRamGb,
                        onValueChange = actions.onCustomRamGbChange,
                        modifier = Modifier.weight(1f),
                        label = { Text(text = copy.customRamLabel) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
            }
            if (state.errors.isNotEmpty() || state.saveErrorMessage != null) {
                Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
                state.errors.forEach { error ->
                    Text(
                        text = copy.errorText(error),
                        style = EnclaveThemeAccessor.spec.typography.bodySmall,
                        color = EnclaveThemeAccessor.colors.error,
                    )
                }
                state.saveErrorMessage?.let { message ->
                    Text(
                        text = message,
                        style = EnclaveThemeAccessor.spec.typography.bodySmall,
                        color = EnclaveThemeAccessor.colors.error,
                    )
                }
            }
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
            EnclavePrimaryButton(
                text = copy.saveAction,
                onClick = actions.onSave,
                enabled = !state.isSaving,
            )
        }
    }
}
