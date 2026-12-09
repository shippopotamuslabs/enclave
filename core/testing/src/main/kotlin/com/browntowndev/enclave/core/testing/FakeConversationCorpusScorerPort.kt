package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.profile.ConversationCorpusScorerPort
import com.browntowndev.enclave.domain.model.profile.SelectedCorpus

/** Configurable [ConversationCorpusScorerPort] fake (ENC-266). */
class FakeConversationCorpusScorerPort : ConversationCorpusScorerPort {
    var result: SelectedCorpus =
        SelectedCorpus(
            corpusRunId = "fake-run",
            selectedConversationIds = emptyList(),
            totalConversationsInCorpus = 0,
            estimatedInputTokens = 0,
            coveragePercent = 0f,
        )
    val calls = mutableListOf<Pair<String, Int>>()

    override suspend fun scoreAndSelect(
        corpusRunId: String,
        tokenBudget: Int,
    ): SelectedCorpus {
        calls += corpusRunId to tokenBudget
        return result
    }
}
