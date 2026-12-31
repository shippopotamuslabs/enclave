package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.component.assignment.CustomHeaderUi

internal class ByokCustomHeaderEditor(
    private val byokState: ByokConfigureStateHolder,
) {
    val onAddCustomHeader: () -> Unit =
        {
            val draft = byokState.apiState.value.presetDraft
            if (draft != null) {
                byokState.apiState.value =
                    byokState.apiState.value.copy(presetDraft = draft.copy(customHeaders = draft.customHeaders + CustomHeaderUi()))
            }
        }

    val onDeleteCustomHeader: (Int) -> Unit =
        { index ->
            val draft = byokState.apiState.value.presetDraft
            if (draft != null) {
                byokState.apiState.value =
                    byokState.apiState.value.copy(
                        presetDraft = draft.copy(customHeaders = draft.customHeaders.toMutableList().apply { removeAt(index) }),
                    )
            }
        }

    val onCleanupCustomHeaders: () -> Unit =
        {
            val draft = byokState.apiState.value.presetDraft
            if (draft != null) {
                byokState.apiState.value =
                    byokState.apiState.value.copy(
                        presetDraft =
                            draft.copy(
                                customHeaders = draft.customHeaders.filter { it.key.isNotBlank() && it.value.isNotBlank() },
                            ),
                    )
            }
        }

    val onCustomHeaderChange: (Int, CustomHeaderUi) -> Unit =
        { index, header ->
            val draft = byokState.apiState.value.presetDraft
            if (draft != null) {
                byokState.apiState.value =
                    byokState.apiState.value.copy(
                        presetDraft = draft.copy(customHeaders = draft.customHeaders.toMutableList().apply { this[index] = header }),
                    )
            }
        }
}
