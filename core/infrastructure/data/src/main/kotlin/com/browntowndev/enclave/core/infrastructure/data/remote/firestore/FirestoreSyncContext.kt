package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.FirestoreSensitiveFieldRepairer
import com.browntowndev.enclave.core.infrastructure.data.repository.SettingsRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.sync.EmbeddingRegenerationCoordinator
import com.browntowndev.enclave.core.infrastructure.data.sync.SearchToolSettingsSyncQueue
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.google.firebase.firestore.FirebaseFirestore
import java.util.concurrent.atomic.AtomicBoolean

// ENC-943 (LongParameterList): Cohesive input contract for this single operation.
@Suppress("LongParameterList")
internal class FirestoreSyncContext(
    private val firestoreProvider: () -> FirebaseFirestore,
    val daos: FirestoreSyncDaos,
    val localEncryption: LocalDataEncryptionService,
    val sensitiveSelfHealer: SensitivePersistenceSelfHealer,
    val firestoreSensitiveFieldRepairer: FirestoreSensitiveFieldRepairer,
    val cryptoManager: CryptoManagerPort,
    val loggingPort: LoggingPort,
    val apiKeyManager: ApiKeyManager,
    val embeddingCoordinator: EmbeddingRegenerationCoordinator,
    val userIdProvider: () -> String?,
    val purgeInProgress: AtomicBoolean,
    // Both optional in the constructor for test factories that don't exercise the
    // search-tool-settings sync path. Production wiring always supplies them via
    // `DataModule`.
    val searchToolSettingsSyncQueue: SearchToolSettingsSyncQueue? = null,
    val settingsRepository: SettingsRepositoryImpl? = null,
) {
    // ENC-943 (LongParameterList): Hilt DI constructor: each parameter is a distinct port/use case.
    @Suppress("LongParameterList")
    constructor(
        firestore: FirebaseFirestore,
        daos: FirestoreSyncDaos,
        localEncryption: LocalDataEncryptionService,
        sensitiveSelfHealer: SensitivePersistenceSelfHealer,
        firestoreSensitiveFieldRepairer: FirestoreSensitiveFieldRepairer,
        cryptoManager: CryptoManagerPort,
        loggingPort: LoggingPort,
        apiKeyManager: ApiKeyManager,
        embeddingCoordinator: EmbeddingRegenerationCoordinator,
        userIdProvider: () -> String?,
        purgeInProgress: AtomicBoolean,
        searchToolSettingsSyncQueue: SearchToolSettingsSyncQueue? = null,
        settingsRepository: SettingsRepositoryImpl? = null,
    ) : this(
        firestoreProvider = { firestore },
        daos = daos,
        localEncryption = localEncryption,
        sensitiveSelfHealer = sensitiveSelfHealer,
        firestoreSensitiveFieldRepairer = firestoreSensitiveFieldRepairer,
        cryptoManager = cryptoManager,
        loggingPort = loggingPort,
        apiKeyManager = apiKeyManager,
        embeddingCoordinator = embeddingCoordinator,
        userIdProvider = userIdProvider,
        purgeInProgress = purgeInProgress,
        searchToolSettingsSyncQueue = searchToolSettingsSyncQueue,
        settingsRepository = settingsRepository,
    )

    val firestore: FirebaseFirestore
        get() = firestoreProvider()
    companion object {
        const val TAG = "FirestoreDataSource"
        const val FIRESTORE_DELETE_PAGE_SIZE = 400L
    }

    suspend fun ensurePlaceholderMessage(
        messageId: MessageId,
        chatId: ChatId,
    ) {
        if (purgeInProgress.get()) return
        if (chatId.value.isBlank()) return
        if (messageId.value.isBlank()) return
        daos.firestoreSyncPlaceholderDao.insertPlaceholderChatAndMessage(
            chatEntity =
                ChatEntity(
                    id = chatId,
                    name =
                        localEncryption.encryptString(
                            "Syncing...",
                            AadContext("ChatEntity", "name", chatId.value).toBytes(),
                        ),
                    created = java.util.Date(0),
                    lastModified = java.util.Date(0),
                    pinned = false,
                    updatedAt = 0L,
                    deleted = false,
                    pendingSync = 0,
                ),
            messageEntity =
                MessageEntity(
                    id = messageId,
                    chatId = chatId,
                    content =
                        localEncryption.encryptString(
                            "Syncing...",
                            AadContext("MessageEntity", "content", messageId.value).toBytes(),
                        ),
                    role = Role.USER,
                    messageState = MessageState.COMPLETE,
                    createdAt = 0L,
                    pendingSync = 0,
                ),
        )
    }

    suspend fun cleanupOrphanedPlaceholderChats() {
        if (purgeInProgress.get()) return
        val removed = daos.chatDao.deleteOrphanedPlaceholders()
        if (removed > 0) {
            loggingPort.debug(TAG, "Removed $removed orphaned placeholder chat(s)")
        }
    }
}
