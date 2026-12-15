package com.browntowndev.enclave.core.ui.component.download

import com.browntowndev.enclave.application.usecase.download.InFeatureOptionalPackUseCases
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.download.FeaturePackScope
import com.browntowndev.enclave.domain.model.download.InFeatureOptionalPackPrompt
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Shared coordinator for in-feature optional-pack prompts and actions (ENC-862).
 *
 * Owns the prompt observation for one [FeaturePackScope] and routes the four pack actions through
 * [ViewModelErrorHandler] as expected failures. Call [start] once with the ViewModel lifecycle
 * scope before observing [prompt] or invoking actions.
 */
class InFeatureOptionalPackCoordinator
    @Inject
    constructor(
        private val optionalPackUseCases: InFeatureOptionalPackUseCases,
        private val errorHandler: ViewModelErrorHandler,
    ) {
        private val activePrompt = MutableStateFlow<InFeatureOptionalPackPrompt?>(null)
        private val _prompt = MutableStateFlow<InFeatureOptionalPackPromptUi?>(null)
        val prompt: StateFlow<InFeatureOptionalPackPromptUi?> = _prompt.asStateFlow()

        private var operationNamePrefix: String = ""
        private var devErrorMessage: String = "Optional pack action failed"
        private var started = false

        fun start(
            scope: CoroutineScope,
            featureScope: FeaturePackScope,
            operationNamePrefix: String,
        ) {
            if (started) return
            started = true
            this.operationNamePrefix = operationNamePrefix
            this.devErrorMessage =
                "${operationNamePrefix.replaceFirstChar { it.uppercaseChar() }} optional pack action failed"
            scope.launch {
                optionalPackUseCases.observePrompt(featureScope).collect { prompt ->
                    activePrompt.value = prompt
                    _prompt.value = prompt?.toUi()
                }
            }
        }

        fun onDownload(scope: CoroutineScope) {
            val prompt = activePrompt.value ?: return
            scope.launch(exceptionHandler("download", "Could not start pack download.")) {
                optionalPackUseCases.executeAction.startDownload(prompt).getOrThrow()
            }
        }

        fun onDecline(scope: CoroutineScope) {
            val prompt = activePrompt.value ?: return
            scope.launch(exceptionHandler("decline", "Could not save pack preference.")) {
                optionalPackUseCases.executeAction.declineOffer(prompt.packId).getOrThrow()
            }
        }

        fun onRepair(scope: CoroutineScope) {
            val prompt = activePrompt.value ?: return
            scope.launch(exceptionHandler("repair", "Could not repair pack.")) {
                optionalPackUseCases.executeAction.repairPack(prompt).getOrThrow()
            }
        }

        fun onUnassign(scope: CoroutineScope) {
            val prompt = activePrompt.value ?: return
            scope.launch(exceptionHandler("unassign", "Could not unassign pack.")) {
                optionalPackUseCases.executeAction.unassignBrokenPack(prompt).getOrThrow()
            }
        }

        private fun exceptionHandler(
            action: String,
            userMessage: String,
        ) = errorHandler.coroutineExceptionHandler(
            operationName = "$operationNamePrefix.optional_pack.$action",
            devMessage = devErrorMessage,
            userMessage = userMessage,
            classification = FailureClassification.EXPECTED,
        )
    }
