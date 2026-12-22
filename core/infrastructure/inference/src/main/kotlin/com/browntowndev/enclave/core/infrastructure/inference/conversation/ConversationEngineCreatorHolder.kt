package com.browntowndev.enclave.core.infrastructure.inference.conversation

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine

internal class ConversationEngineCreatorHolder {
    var override: LiteRtEngineCreator? = null

    // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    fun create(
        modelPath: String,
        backend: Backend,
        visionBackend: Backend?,
        contextWindow: Int,
        cacheDir: String?,
        defaultCreator: LiteRtEngineCreator,
    ): Engine =
        override?.invoke(modelPath, backend, visionBackend, contextWindow, cacheDir)
            ?: defaultCreator(modelPath, backend, visionBackend, contextWindow, cacheDir)
}
