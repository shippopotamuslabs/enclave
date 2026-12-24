package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.domain.util.TokenCounter

/**
 * Chooses which [ModelType] should run Rust agent-loop summary compaction.
 *
 * The DEFAULT slot is used only when it is a hosted (non-local) model whose context window can fit the
 * full summarize payload plus the summary output reserve. Otherwise the active turn's model
 * is used so we do not spin up a second on-device runtime.
 */
class ResolveCompactionSummaryModelUseCase(
    private val activeModelProvider: ActiveModelProviderPort,
    private val tokenCounter: TokenCounter,
) {
    suspend fun invoke(
        activeTurnModelType: ModelType,
        messagesToSummarize: List<ChatMessage>,
        summaryOutputTokenReserve: Int = DEFAULT_SUMMARY_OUTPUT_TOKEN_RESERVE,
    ): ModelType {
        val requiredContextTokens =
            messagesToSummarize.sumOf { tokenCounter.countTokens(it.content) } +
                summaryOutputTokenReserve

        val defaultConfig = activeModelProvider.getActiveConfiguration(ModelType.DEFAULT)
        if (defaultConfig != null && !defaultConfig.isLocal) {
            val defaultContextWindow = defaultConfig.contextWindow
            if (defaultContextWindow != null && defaultContextWindow >= requiredContextTokens) {
                return ModelType.DEFAULT
            }
        }

        return activeTurnModelType
    }

    private companion object {
        const val DEFAULT_SUMMARY_OUTPUT_TOKEN_RESERVE = 1024
    }
}
