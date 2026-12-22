package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.util.ToolIntentActivationDecision
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.memory.Memory

enum class TurnContextLane {
    LOCAL,
    EXTERNAL,
}

/**
 * One turn-context capability (ENC-916 slice 1). The preparer runs
 * LOCAL-lane contributors first, then EXTERNAL contributors
 * concurrently, and merges results in list order; failures outside
 * each contributor's degraded zone propagate as they did inline.
 */
interface TurnContextContributor {
    val lane: TurnContextLane get() = TurnContextLane.EXTERNAL

    suspend fun contribute(context: TurnContext): TurnContextContribution
}

/** Immutable per-turn inputs shared by every contributor. */
class TurnContext(
    val prompt: String, val chatId: ChatId, val userMessageId: MessageId, val assistantMessageId: MessageId,
    val modelType: ModelType, val config: ActiveModelConfiguration?, val embedding: FloatArray?,
    val intentDecision: ToolIntentActivationDecision, val xSearchConfigured: Boolean,
)

/** Capability output; contributors return only the payload they own. */
sealed interface TurnContextContribution {
    data object Empty : TurnContextContribution

    data class MemoryContribution(
        val coreMemories: List<Memory>,
        val retrievedMemories: List<Memory>,
    ) : TurnContextContribution

    data class WebSearchContribution(
        val sources: List<WebSearchSource>,
        val resultJson: String?,
    ) : TurnContextContribution

    data class XSearchContribution(
        val sources: List<WebSearchSource>,
        val resultJson: String?,
    ) : TurnContextContribution
}
