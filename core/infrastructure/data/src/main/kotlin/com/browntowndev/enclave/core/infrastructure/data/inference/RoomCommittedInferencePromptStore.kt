package com.browntowndev.enclave.core.infrastructure.data.inference

import com.browntowndev.enclave.core.infrastructure.data.local.MessageCommittedInferencePromptDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageCommittedInferencePromptEntity
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptionLockedException
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceLockedException
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.application.port.inference.CommittedInferencePromptPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.qualifier.ApplicationScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
// ENC-780: the committed-prompt port is synchronous; runBlocking bridges its
// suspend DAO work at these two sites only.
@Suppress("ForbiddenProductionRunBlockingAndRawScope")
class RoomCommittedInferencePromptStore
    @Inject
    constructor(
        private val dao: MessageCommittedInferencePromptDao,
        @param:ApplicationScope private val scope: CoroutineScope,
        private val logger: LoggingPort,
        private val localEncryption: LocalDataEncryptionService = LocalDataEncryptionService.NoOp,
    ) : CommittedInferencePromptPort {
        private val cache = ConcurrentHashMap<MessageId, String>()

        override fun commit(
            userMessageId: MessageId,
            content: String,
        ) {
            if (!localEncryption.isUnlocked()) {
                throwVaultLocked()
            }
            cache[userMessageId] = content
            scope.launch(Dispatchers.IO) {
                try {
                    dao.insertOrUpdate(
                        MessageCommittedInferencePromptEntity(
                            messageId = userMessageId,
                            inferenceContent = content,
                            updatedAt = System.currentTimeMillis(),
                        ),
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    cache.remove(userMessageId, content)
                    logger.error(
                        "RoomCommittedInferencePromptStore",
                        "Failed to commit prompt for message: $userMessageId",
                        e,
                    )
                }
            }
        }

        override fun get(userMessageId: MessageId): String? {
            if (!localEncryption.isUnlocked()) {
                throwVaultLocked()
            }
            val cached = cache[userMessageId]
            if (cached != null) {
                return cached
            }
            return try {
                runBlocking(Dispatchers.IO) {
                    val plaintext = dao.getByMessageId(userMessageId)?.inferenceContent
                    if (plaintext != null) {
                        cache[userMessageId] = plaintext
                    }
                    plaintext
                }
            } catch (locked: SensitivePersistenceLockedException) {
                throwVaultLocked(locked)
            } catch (locked: EncryptionLockedException) {
                throwVaultLocked(locked)
            } catch (e: Exception) {
                logger.error(
                    "RoomCommittedInferencePromptStore",
                    "Failed to get prompt for message: $userMessageId",
                    e,
                )
                null
            }
        }

        override fun getAll(userMessageIds: List<MessageId>): Map<MessageId, String> {
            if (!localEncryption.isUnlocked()) {
                throwVaultLocked()
            }
            val result = mutableMapOf<MessageId, String>()
            val missing = mutableListOf<MessageId>()
            for (id in userMessageIds.distinct()) {
                val cached = cache[id]
                if (cached != null) {
                    result[id] = cached
                } else {
                    missing += id
                }
            }
            if (missing.isEmpty()) {
                return result
            }
            try {
                runBlocking(Dispatchers.IO) {
                    dao.getByMessageIds(missing).forEach { entity ->
                        cache[entity.messageId] = entity.inferenceContent
                        result[entity.messageId] = entity.inferenceContent
                    }
                }
            } catch (locked: SensitivePersistenceLockedException) {
                throwVaultLocked(locked)
            } catch (locked: EncryptionLockedException) {
                throwVaultLocked(locked)
            } catch (e: Exception) {
                logger.error(
                    "RoomCommittedInferencePromptStore",
                    "Failed to get committed prompts for messages: $missing",
                    e,
                )
            }
            return result
        }

        override fun clear(userMessageId: MessageId) {
            cache.remove(userMessageId)
            scope.launch(Dispatchers.IO) {
                try {
                    dao.deleteByMessageId(userMessageId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.error(
                        "RoomCommittedInferencePromptStore",
                        "Failed to clear prompt for message: $userMessageId",
                        e,
                    )
                }
            }
        }

        private fun throwVaultLocked(cause: Exception? = null): Nothing {
            val locked = SensitivePersistenceLockedException("Vault locked")
            if (cause != null) locked.initCause(cause)
            throw locked
        }
    }
