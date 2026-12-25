package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.repository.SharePort
import com.browntowndev.enclave.application.port.repository.StudioPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.error.UpstreamProviderException
import com.browntowndev.enclave.domain.model.share.SharedChat
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.storage.FirebaseStorage
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FirestoreShareRepository
    private constructor(
        private val firestoreProvider: () -> FirebaseFirestore,
        private val functions: FirebaseFunctions,
        private val storage: FirebaseStorage,
        private val studioRepository: StudioPort,
        private val loggingPort: LoggingPort,
    ) : SharePort {
        private val delegate =
            FirestoreShareRepositoryDelegate(
                functions = functions,
                storage = storage,
                studioRepository = studioRepository,
                loggingPort = loggingPort,
                firestore = firestore,
            )

        @Inject
        constructor(
            firestoreProvider: javax.inject.Provider<FirebaseFirestore>,
            functions: FirebaseFunctions,
            storage: FirebaseStorage,
            studioRepository: StudioPort,
            loggingPort: LoggingPort,
        ) : this(
            firestoreProvider = { firestoreProvider.get() },
            functions = functions,
            storage = storage,
            studioRepository = studioRepository,
            loggingPort = loggingPort,
        )

        constructor(
            firestore: FirebaseFirestore,
            functions: FirebaseFunctions,
            storage: FirebaseStorage,
            studioRepository: StudioPort,
            loggingPort: LoggingPort,
        ) : this(
            firestoreProvider = { firestore },
            functions = functions,
            storage = storage,
            studioRepository = studioRepository,
            loggingPort = loggingPort,
        )

        private val firestore: FirebaseFirestore
            get() = firestoreProvider()

        internal companion object {
            const val ENCRYPTION_VERSION = "aes-gcm-v1"
            const val ENCRYPTED_MEDIA_CONTENT_TYPE = "application/octet-stream"
            const val KEY_LENGTH_BYTES = 32
            const val IV_LENGTH_BYTES = 12
        }

        override suspend fun shareChat(
            messages: List<Message>,
            chatId: ChatId?,
        ): SharedChat =
            try {
                delegate.shareChatInternal(messages, chatId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw UpstreamProviderException(e.message, e)
            }

        override suspend fun getSharedChat(
            shareId: String,
            decryptionKey: String?,
        ): SharedChat? =
            try {
                delegate.getSharedChatInternal(shareId, decryptionKey)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw UpstreamProviderException(e.message, e)
            }
    }
