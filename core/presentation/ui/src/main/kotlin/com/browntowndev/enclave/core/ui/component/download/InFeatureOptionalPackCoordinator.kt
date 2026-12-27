package com.browntowndev.enclave.core.ui.component.download

import com.browntowndev.enclave.application.usecase.download.InFeatureOptionalPackUseCases
import com.browntowndev.enclave.core.ui.error.OperationOutcomeEmitter
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.download.FeaturePackScope
import com.browntowndev.enclave.domain.model.download.InFeatureOptionalPackPrompt
import com.browntowndev.enclave.domain.model.download.InFeaturePackOfferKind
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CancellationException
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
 *
 * Repair-prompt outcomes (ENC-1168): this coordinator is the exactly-once owner of the
 * `optional_pack.repair_prompt` operation outcome. Every collected prompt updates the UI
 * state, but emission is deduped by selection identity: a REPAIR_PACK prompt emits only
 * when its packId differs from the last emitted repair packId. A null prompt clears that
 * memory; OFFER_DOWNLOAD emits nothing and does not clear it. Cancellation emits nothing.
 * Action failures route through [ViewModelErrorHandler] with bounded context (ENC-1171).
 */
class InFeatureOptionalPackCoordinator
    @Inject
    constructor(
        private val optionalPackUseCases: InFeatureOptionalPackUseCases,
        private val errorHandler: ViewModelErrorHandler,
        private val operationOutcomeEmitter: OperationOutcomeEmitter,
    ) {
        private val activePrompt = MutableStateFlow<InFeatureOptionalPackPrompt?>(null)
        private val _prompt = MutableStateFlow<InFeatureOptionalPackPromptUi?>(null)
        val prompt: StateFlow<InFeatureOptionalPackPromptUi?> = _prompt.asStateFlow()

        private var operationNamePrefix: String = ""
        private var started = false
        private var lastEmittedRepairPackId: String? = null

        fun start(
            scope: CoroutineScope,
            featureScope: FeaturePackScope,
            operationNamePrefix: String,
        ) {
            if (started) return
            started = true
            this.operationNamePrefix = operationNamePrefix
            scope.launch {
                optionalPackUseCases.observePrompt(featureScope)
                    .collect { prompt ->
                        activePrompt.value = prompt
                        _prompt.value = prompt?.toUi()
                        // Emit after the UI state is set so telemetry never delays the UI.
                        emitRepairPromptOutcome(prompt)
                    }
            }
        }

        // Dedupe per selection: one emit per pack until a null prompt clears the memory.
        // Evidence message is bounded in fixed order; identifiers are catalog file names, never paths or sha256 values.
        private suspend fun emitRepairPromptOutcome(prompt: InFeatureOptionalPackPrompt?) {
            if (prompt == null) {
                lastEmittedRepairPackId = null
                return
            }
            if (prompt.kind != InFeaturePackOfferKind.REPAIR_PACK) return
            if (prompt.packId == lastEmittedRepairPackId) return
            // Record the packId before the emit so recomposition cannot
            // spam the same outcome; a transient emit failure degrades to
            // the helper's logged warning. Cancellation rethrows inside
            // the helper.
            lastEmittedRepairPackId = prompt.packId
            operationOutcomeEmitter.emitFailure(
                tag = TAG,
                warningPrefix = "Failed to emit repair prompt outcome",
                operationName = "$operationNamePrefix.optional_pack.repair_prompt",
                failureClass = FailureClassification.EXPECTED,
                errorType = evidenceErrorType(prompt),
                errorMessage = repairEvidenceMessage(prompt),
            )
        }

        private fun repairEvidenceMessage(prompt: InFeatureOptionalPackPrompt): String {
            val segments = mutableListOf<String>()
            prompt.evidence.repairReason?.let { segments += it.code }
            segments += "pack=${prompt.packId}"
            if (prompt.affectedSlots.isNotEmpty()) {
                segments += "slots=${prompt.affectedSlots.joinToString(",") { it.name }}"
            }
            prompt.evidence.missingOrInvalidFileNames.takeIf { it.isNotEmpty() }?.let {
                segments += "missing=${it.joinToString(",")}"
            }
            prompt.evidence.hashFailedArtifactFileNames.takeIf { it.isNotEmpty() }?.let {
                segments += "hash_failed=${it.joinToString(",")}"
            }
            prompt.evidence.partialArtifactFileNames.takeIf { it.isNotEmpty() }?.let {
                segments += "partial=${it.joinToString(",")}"
            }
            val evidence = segments.joinToString(" ")
            val detail = prompt.errorMessage
            return if (detail.isNullOrBlank()) evidence else "$evidence | $detail"
        }

        fun onDownload(scope: CoroutineScope) {
            val prompt = activePrompt.value ?: return
            runAction(scope, prompt, "download", "Could not start pack download.") {
                optionalPackUseCases.executeAction.startDownload(prompt).getOrThrow()
            }
        }

        fun onDecline(scope: CoroutineScope) {
            val prompt = activePrompt.value ?: return
            runAction(scope, prompt, "decline", "Could not save pack preference.") {
                optionalPackUseCases.executeAction.declineOffer(prompt.packId).getOrThrow()
            }
        }

        fun onRepair(scope: CoroutineScope) {
            val prompt = activePrompt.value ?: return
            runAction(scope, prompt, "repair", "Could not repair pack.") {
                optionalPackUseCases.executeAction.repairPack(prompt).getOrThrow()
            }
        }

        fun onUnassign(scope: CoroutineScope) {
            val prompt = activePrompt.value ?: return
            runAction(scope, prompt, "unassign", "Could not unassign pack.") {
                optionalPackUseCases.executeAction.unassignBrokenPack(prompt).getOrThrow()
            }
        }

        private fun runAction(
            scope: CoroutineScope,
            prompt: InFeatureOptionalPackPrompt,
            action: String,
            userMessage: String,
            execute: suspend () -> Unit,
        ) {
            scope.launch {
                try {
                    execute()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    errorHandler.handleExpected(
                        operationName = "$operationNamePrefix.optional_pack.$action",
                        userMessage = userMessage,
                        cause = e,
                        errorType = packActionErrorType(e, prompt, action),
                        devMessage = "pack_action_failed;pack=${prompt.packId};action=$action",
                    )
                }
            }
        }

        private fun evidenceErrorType(prompt: InFeatureOptionalPackPrompt): OperationErrorType =
            if (prompt.evidence.hasPrimaryHashReason) {
                OperationErrorType.SHA256_MISMATCH
            } else {
                OperationErrorType.RESOURCE_NOT_FOUND
            }

        private fun packActionErrorType(
            cause: Throwable,
            prompt: InFeatureOptionalPackPrompt,
            action: String,
        ): OperationErrorType =
            (cause as? ProvidedInferenceException)?.let {
                OperationErrorType.fromHttpStatus(it.httpStatus).takeIf { type -> type != OperationErrorType.UNKNOWN }
            }
                ?: if (action == "repair") {
                    evidenceErrorType(prompt)
                } else {
                    OperationErrorType.RESOURCE_NOT_FOUND
                }

        private companion object {
            const val TAG = "InFeatureOptionalPackCoordinator"
        }
    }
