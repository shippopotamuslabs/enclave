package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.application.usecase.chat.ChatUseCases
import com.browntowndev.enclave.application.usecase.chat.StageImageAttachmentUseCase
import com.browntowndev.enclave.feature.chat.ChatModeUi
import com.browntowndev.enclave.feature.chat.ChatOperationNames
import com.browntowndev.enclave.feature.chat.PipelineStepUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Pure input/presentation controller (ENC-525 classification): owns input text, mode, model override and attachment selection state; storage staging runs behind use cases. */
// ENC-943 (TooManyFunctions, 18 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions")
class ChatInputCoordinator
    @Inject
    constructor(
        private val stageImageAttachmentUseCase: StageImageAttachmentUseCase,
        private val chatUseCases: ChatUseCases,
        private val errorHandler: ViewModelErrorHandler,
    ) {
        private val _inputText = MutableStateFlow("")
        val inputText: StateFlow<String> = _inputText.asStateFlow()

        private val _selectedImageUris = MutableStateFlow<List<String>>(emptyList())
        val selectedImageUris: StateFlow<List<String>> = _selectedImageUris.asStateFlow()

        private val _selectedFileName = MutableStateFlow<String?>(null)
        val selectedFileName: StateFlow<String?> = _selectedFileName.asStateFlow()

        private val _selectedFileText = MutableStateFlow<String?>(null)
        val selectedFileText: StateFlow<String?> = _selectedFileText.asStateFlow()

        private val _selectedMode = MutableStateFlow(ChatModeUi.FAST)
        val selectedMode: StateFlow<ChatModeUi> = _selectedMode.asStateFlow()

        private val _selectedModelOverride = MutableStateFlow<ChatModelOverride?>(null)
        val selectedModelOverride: StateFlow<ChatModelOverride?> = _selectedModelOverride.asStateFlow()

        private val _councilSeatOverrides =
            MutableStateFlow<Map<PipelineStepUi, ChatModelOverride>>(emptyMap())
        val councilSeatOverrides: StateFlow<Map<PipelineStepUi, ChatModelOverride>> =
            _councilSeatOverrides.asStateFlow()

        private val _councilSeatPickerSeat = MutableStateFlow<PipelineStepUi?>(null)
        val councilSeatPickerSeat: StateFlow<PipelineStepUi?> = _councilSeatPickerSeat.asStateFlow()

        private val _pendingSeatDefault = MutableStateFlow<PendingCouncilSeatDefault?>(null)
        val pendingSeatDefault: StateFlow<PendingCouncilSeatDefault?> = _pendingSeatDefault.asStateFlow()

        private val _pendingSwapDefault = MutableStateFlow<PendingChatSwapDefault?>(null)
        val pendingSwapDefault: StateFlow<PendingChatSwapDefault?> = _pendingSwapDefault.asStateFlow()

        fun onInputChange(text: String) {
            _inputText.value = text
        }

        fun onModeChange(mode: ChatModeUi) {
            if (mode != ChatModeUi.OTHER) {
                clearModelOverride()
                clearPendingSwapDefault()
            }
            // Seat overrides belong to Council mode (ENC-623 R1): leaving
            // COUNCIL clears them, mirroring the model-override rule above.
            if (_selectedMode.value == ChatModeUi.COUNCIL && mode != ChatModeUi.COUNCIL) {
                clearCouncilSeatOverrides()
            }
            _selectedMode.value = mode
        }

        fun onModelOverrideSelected(override: ChatModelOverride) {
            _selectedModelOverride.value = override
            _selectedMode.value = ChatModeUi.OTHER
        }

        fun clearModelOverride() {
            _selectedModelOverride.value = null
        }

        fun onCouncilSeatClick(seat: PipelineStepUi) {
            _councilSeatPickerSeat.value = seat
        }

        fun dismissCouncilSeatPicker() {
            _councilSeatPickerSeat.value = null
        }

        fun onCouncilSeatSelected(seat: PipelineStepUi, override: ChatModelOverride) {
            _councilSeatOverrides.update { current -> current + (seat to override) }
            _pendingSeatDefault.value = PendingCouncilSeatDefault(seat = seat, override = override)
            _councilSeatPickerSeat.value = null
        }

        fun clearPendingSeatDefault() {
            _pendingSeatDefault.value = null
        }

        fun stageSwapDefaultPrompt(override: ChatModelOverride) {
            _pendingSwapDefault.value = PendingChatSwapDefault(override = override)
        }

        fun clearPendingSwapDefault() {
            _pendingSwapDefault.value = null
        }

        fun clearCouncilSeatOverrides() {
            _councilSeatOverrides.value = emptyMap()
            _councilSeatPickerSeat.value = null
            _pendingSeatDefault.value = null
        }

        fun onImagesSelected(
            uris: List<String>,
            scope: CoroutineScope,
            maxItems: Int,
            append: Boolean = true,
        ) {
            if (uris.isEmpty()) return

            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    ChatOperationNames.IMAGE_PREPARE,
                    "Failed to prepare images",
                    "Could not attach the selected images. Please try again.",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val currentStagedUris = if (append) _selectedImageUris.value else emptyList()
                val availableSlots = maxItems - currentStagedUris.size
                if (availableSlots <= 0) return@launch
                val limitedNewUris = uris.take(availableSlots)
                val newlyStagedUris = limitedNewUris.map { stageImageAttachmentUseCase(it) }
                _selectedImageUris.value = currentStagedUris + newlyStagedUris
            }
        }

        fun removeImage(uri: String) {
            _selectedImageUris.update { current -> current.filter { it != uri } }
        }

        fun clearSelectedImages() {
            _selectedImageUris.value = emptyList()
        }

        fun trimSelectedImages(maxItems: Int) {
            _selectedImageUris.update { uris -> uris.take(maxItems) }
        }

        fun onFileSelected(
            uri: String?,
            scope: CoroutineScope,
        ) {
            if (uri == null) {
                _selectedFileName.value = null
                _selectedFileText.value = null
                return
            }
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "chat.file.process",
                    "Failed to process file",
                    "Could not read the selected file. Please try again.",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val metadata = chatUseCases.processFileAttachmentUseCase(uri)
                _selectedFileName.value = metadata.name
                _selectedFileText.value = metadata.content
            }
        }

        fun clearSelectedFile() {
            _selectedFileName.value = null
            _selectedFileText.value = null
        }

        fun clearInput() {
            _inputText.value = ""
            _selectedImageUris.value = emptyList()
            _selectedFileName.value = null
            _selectedFileText.value = null
        }

    }

/** A council seat pick awaiting the make-default prompt decision. */
data class PendingCouncilSeatDefault(
    val seat: PipelineStepUi,
    val override: ChatModelOverride,
)

/** A chat picker pick awaiting the make-default prompt decision (ENC-633). */
data class PendingChatSwapDefault(
    val override: ChatModelOverride,
)
