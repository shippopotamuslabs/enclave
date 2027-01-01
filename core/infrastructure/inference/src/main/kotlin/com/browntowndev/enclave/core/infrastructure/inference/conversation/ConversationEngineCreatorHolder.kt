package com.browntowndev.enclave.core.infrastructure.inference.conversation

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine

/** Engine-creation inputs for one LiteRT engine (ENC-1434 grouping of the creator signature). */
internal data class LiteRtEngineRequest(
    val modelPath: String,
    val backend: Backend,
    val visionBackend: Backend?,
    val contextWindow: Int,
    val cacheDir: String?,
)

internal class ConversationEngineCreatorHolder {
    var override: LiteRtEngineCreator? = null

    fun create(
        request: LiteRtEngineRequest,
        defaultCreator: LiteRtEngineCreator,
    ): Engine =
        override?.invoke(request.modelPath, request.backend, request.visionBackend, request.contextWindow, request.cacheDir)
            ?: defaultCreator(request.modelPath, request.backend, request.visionBackend, request.contextWindow, request.cacheDir)
}
