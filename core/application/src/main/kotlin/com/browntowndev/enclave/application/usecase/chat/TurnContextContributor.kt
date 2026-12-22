package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.util.ToolIntentActivationDecision
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.ResolvedImageTarget
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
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
// ENC-943 (LongParameterList, 10 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
class TurnContext(
    val prompt: String, val chatId: ChatId, val userMessageId: MessageId, val assistantMessageId: MessageId,
    val modelType: ModelType, val config: ActiveModelConfiguration?, val embedding: FloatArray?,
    val intentDecision: ToolIntentActivationDecision, val xSearchConfigured: Boolean,
    val historyMessages: List<Message>?,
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

    data class MediaContribution(
        val imageTool: ToolDefinition?,
        val videoTool: ToolDefinition?,
        val musicTool: ToolDefinition?,
    ) : TurnContextContribution
}

/**
 * Vision-routing output. Internal: it carries the module-internal
 * [ChatImageHandling] decision, which must not leak into the public
 * contribution API. It stays top-level internal rather than nested
 * in [TurnContextContribution] because Kotlin rejects internal
 * members inside an interface, and widening [ChatImageHandling] to
 * public would be worse. The routing booleans that fed the
 * [ChatImageHandling] decision inside the contributor are not
 * carried here: no consumer reads them.
 */
internal data class VisionContribution(
    val resolvedImageTarget: ResolvedImageTarget?,
    val imageHandling: ChatImageHandling,
) : TurnContextContribution
