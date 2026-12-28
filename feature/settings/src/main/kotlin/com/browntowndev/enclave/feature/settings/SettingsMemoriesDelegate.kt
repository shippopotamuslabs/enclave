package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.SettingsMemoriesUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsPreferencesUseCases
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

internal class SettingsMemoriesDelegate
    @Inject
    constructor(
        private val preferencesUseCases: SettingsPreferencesUseCases,
        private val memoriesUseCases: SettingsMemoriesUseCases,
        private val errorHandler: ViewModelErrorHandler,
    ) {
        fun onShowMemoriesSheet(
            sheetVisibility: MutableStateFlow<SheetVisibilityState>,
            memoriesState: MutableStateFlow<MemoriesTransientState>,
            show: Boolean,
        ) {
            sheetVisibility.update { it.copy(memories = show) }
            if (!show) {
                memoriesState.update { MemoriesTransientState() }
            }
        }

        fun onAddMemory(memoriesState: MutableStateFlow<MemoriesTransientState>) {
            memoriesState.update {
                it.copy(
                    memoryDraft = StoredMemory(category = MemoryCategoryUi.PREFERENCES),
                    isEditing = true,
                )
            }
        }

        fun onEditMemory(
            memoriesState: MutableStateFlow<MemoriesTransientState>,
            memory: StoredMemory,
        ) {
            memoriesState.update {
                it.copy(
                    memoryDraft = memory,
                    isEditing = true,
                )
            }
        }

        fun onUpdateMemoryDraft(
            memoriesState: MutableStateFlow<MemoriesTransientState>,
            text: String,
            category: MemoryCategoryUi,
        ) {
            memoriesState.update {
                it.copy(
                    memoryDraft =
                        it.memoryDraft?.copy(text = text, category = category)
                            ?: StoredMemory(text = text, category = category),
                )
            }
        }

        fun onSaveMemory(
            scope: CoroutineScope,
            memoriesState: MutableStateFlow<MemoriesTransientState>,
        ) {
            val draft = memoriesState.value.memoryDraft ?: return
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.memories.save",
                    "Failed to save memory",
                    "Failed to save memory",
                    classification = FailureClassification.EXPECTED,
                    errorTypeForCause = ::settingsFailureErrorType,
                ),
            ) {
                if (draft.id.isEmpty()) {
                    memoriesUseCases.insertMemory(draft.category.toDomain(), draft.text)
                } else {
                    memoriesUseCases.updateMemory(draft.id, draft.text, draft.category.toDomain())
                }
                memoriesState.update { MemoriesTransientState() }
            }
        }

        fun onCancelMemoryEdit(memoriesState: MutableStateFlow<MemoriesTransientState>) {
            memoriesState.update { MemoriesTransientState() }
        }

        fun onDeleteMemory(
            scope: CoroutineScope,
            memoryId: String,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.memories.delete",
                    "Failed to delete memory",
                    "Failed to delete memory",
                    classification = FailureClassification.EXPECTED,
                    errorTypeForCause = ::settingsFailureErrorType,
                ),
            ) {
                memoriesUseCases.deleteMemory(memoryId)
            }
        }

        fun onAllowMemoriesChange(
            scope: CoroutineScope,
            enabled: Boolean,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.memories.setting.update",
                    "Failed to update memories setting",
                    "Failed to update setting",
                    classification = FailureClassification.EXPECTED,
                    errorTypeForCause = ::settingsFailureErrorType,
                ),
            ) {
                preferencesUseCases.updateAllowMemories(enabled)
            }
        }

        fun onDeleteAllMemories(
            scope: CoroutineScope,
            memories: List<StoredMemory>,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.memories.delete.all",
                    "Failed to delete all memories",
                    "Failed to delete all memories",
                    classification = FailureClassification.EXPECTED,
                    errorTypeForCause = ::settingsFailureErrorType,
                ),
            ) {
                memories.forEach {
                    memoriesUseCases.deleteMemory(it.id)
                }
            }
        }
    }
