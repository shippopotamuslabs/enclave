package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.Chat
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import javax.inject.Inject

class SearchChatsUseCase
    @Inject
    constructor(
        private val chatRepository: ChatPort,
        private val messageRepository: MessagePort,
        private val embeddingEngine: EmbeddingEnginePort,
    ) {
        operator fun invoke(query: String): Flow<List<Chat>> =
            flow {
                if (query.isBlank()) {
                    emitAll(chatRepository.getAllChats())
                    return@flow
                }

                val queryVector = embeddingEngine.getEmbedding(query)
                val messageIds = messageRepository.searchSimilarMessages(queryVector)
                emitAll(chatRepository.searchChats(query, messageIds))
            }
    }
