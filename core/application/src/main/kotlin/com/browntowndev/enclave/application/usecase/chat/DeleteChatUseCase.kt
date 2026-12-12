/*
 * Copyright 2024 Enclave
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.cac.NoopCacSessionLifecyclePort
import com.browntowndev.enclave.application.port.inference.CommittedInferenceTranscriptPort
import com.browntowndev.enclave.application.port.inference.MonotonicToolActivationPort
import com.browntowndev.enclave.application.port.inference.NoopCommittedInferenceTranscriptPort
import com.browntowndev.enclave.application.port.inference.NoopMonotonicToolActivationPort
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import javax.inject.Inject

/**
 * Use case for deleting a chat by its ID.
 * This will cascade delete all associated messages due to foreign key constraints.
 */
class DeleteChatUseCase
    @Inject
    constructor(
        private val chatRepository: ChatPort,
        private val monotonicToolActivation: MonotonicToolActivationPort = NoopMonotonicToolActivationPort,
        private val committedInferenceTranscripts: CommittedInferenceTranscriptPort = NoopCommittedInferenceTranscriptPort,
        private val cacLifecycle: CacSessionLifecyclePort = NoopCacSessionLifecyclePort,
    ) {
        /**
         * Deletes a chat by its ID.
         *
         * @param chatId The ID of the chat to delete
         */
        suspend operator fun invoke(chatId: ChatId) {
            monotonicToolActivation.clearSession(chatId)
            committedInferenceTranscripts.clear(chatId)
            chatRepository.deleteChat(chatId)
            // Best-effort daemon cleanup after the delete commits; an unreachable
            // daemon leaves a tombstone the stop worker retries (ENC-388).
            cacLifecycle.onChatDeleted(chatId.value)
        }
    }
