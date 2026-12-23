package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.port.repository.SharePort
import com.browntowndev.enclave.application.port.repository.StudioPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.exception.SubscriptionRequiredException
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.error.UpstreamProviderException
import com.browntowndev.enclave.domain.model.share.SharedChat
import com.browntowndev.enclave.domain.model.share.SharedMessage
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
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
        private val entitlementPort: EntitlementPort,
    ) : SharePort {
        @Inject
        constructor(
            firestoreProvider: javax.inject.Provider<FirebaseFirestore>,
            functions: FirebaseFunctions,
            storage: FirebaseStorage,
            studioRepository: StudioPort,
            loggingPort: LoggingPort,
            entitlementPort: EntitlementPort,
        ) : this(
            firestoreProvider = { firestoreProvider.get() },
            functions = functions,
            storage = storage,
            studioRepository = studioRepository,
            loggingPort = loggingPort,
            entitlementPort = entitlementPort,
        )

        constructor(
            firestore: FirebaseFirestore,
            functions: FirebaseFunctions,
            storage: FirebaseStorage,
            studioRepository: StudioPort,
            loggingPort: LoggingPort,
            entitlementPort: EntitlementPort,
        ) : this(
            firestoreProvider = { firestore },
            functions = functions,
            storage = storage,
            studioRepository = studioRepository,
            loggingPort = loggingPort,
            entitlementPort = entitlementPort,
        )

        private val firestore: FirebaseFirestore
            get() = firestoreProvider()

        private companion object {
            private const val TAG = "FirestoreShareRepo"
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
                shareChatInternal(messages, chatId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SubscriptionRequiredException) {
                throw e
            } catch (e: Exception) {
                throw UpstreamProviderException(e.message, e)
            }

        private suspend fun shareChatInternal(
            messages: List<Message>,
            chatId: ChatId?,
        ): SharedChat {
            if (entitlementPort.entitlementState.value is EntitlementState.NotEntitled) {
                throw SubscriptionRequiredException()
            }
            val initResult =
                functions
                    .getHttpsCallable("initSharedChatUpload")
                    .call(emptyMap<String, Any>())
                    .await()

            @Suppress("UNCHECKED_CAST")
            val initData = initResult.data as Map<String, Any>
            val shareId = initData["shareId"] as String
            val mediaList = mutableListOf<com.browntowndev.enclave.domain.model.share.SharedMedia>()
            val mediaPaths = mutableListOf<String>()

            val key = ByteArray(KEY_LENGTH_BYTES)
            val salt = ByteArray(16)
            val secureRandom = SecureRandom()
            secureRandom.nextBytes(key)
            secureRandom.nextBytes(salt)

            val secretKey = SecretKeySpec(key, "AES")

            val sharedMessages =
                buildSharedMessages(
                    messages = messages,
                    shareId = shareId,
                    secretKey = secretKey,
                    mediaPaths = mediaPaths,
                    mediaList = mediaList,
                )

            val payload =
                com.browntowndev.enclave.domain.model.share.SharedChat(
                    id = shareId,
                    messages = sharedMessages,
                    media = mediaList,
                    createdAt = System.currentTimeMillis(),
                    expiresAt = System.currentTimeMillis() + 7 * 24 * 60 * 60 * 1000L,
                    shareUrl = "", // Populated by server
                    sourceChatId = chatId?.value,
                )

            val encrypted =
                encryptSharedPayload(
                    payload = payload,
                    secretKey = secretKey,
                    salt = salt,
                    key = key,
                )

            val (finalShareId, shareUrl) =
                uploadSharePayload(
                    shareId = shareId,
                    encrypted = encrypted,
                    mediaPaths = mediaPaths,
                )

            return payload.copy(id = finalShareId, shareUrl = shareUrl)
        }

        private class EncryptedSharePayload(
            val base64Payload: String,
            val base64Iv: String,
            val base64Salt: String,
            val base64Key: String,
        )

        private suspend fun buildSharedMessages(
            messages: List<Message>,
            shareId: String,
            secretKey: SecretKeySpec,
            mediaPaths: MutableList<String>,
            mediaList: MutableList<com.browntowndev.enclave.domain.model.share.SharedMedia>,
        ): List<SharedMessage> =
            messages.map { message ->
                val attachedImageMediaIds =
                    uploadEncryptedMedia(
                        uris = message.content.imageUris,
                        shareId = shareId,
                        secretKey = secretKey,
                        mediaPaths = mediaPaths,
                        mediaList = mediaList,
                    )
                val generatedMediaIds =
                    uploadEncryptedMedia(
                        uris = message.content.generatedMediaUris,
                        shareId = shareId,
                        secretKey = secretKey,
                        mediaPaths = mediaPaths,
                        mediaList = mediaList,
                    )

                val fileAttachments =
                    message.content.fileAttachments.map { attachment ->
                        com.browntowndev.enclave.domain.model.share.SharedFileAttachment(
                            name = attachment.name,
                            content = attachment.content,
                        )
                    }

                SharedMessage(
                    role = message.role.name.lowercase(),
                    content = message.content.text,
                    timestamp = message.createdAt ?: System.currentTimeMillis(),
                    modelDisplayName = message.modelType?.name ?: "",
                    attachedImageMediaIds = attachedImageMediaIds,
                    generatedMediaIds = generatedMediaIds,
                    fileAttachments = fileAttachments,
                )
            }

        private fun encryptSharedPayload(
            payload: com.browntowndev.enclave.domain.model.share.SharedChat,
            secretKey: SecretKeySpec,
            salt: ByteArray,
            key: ByteArray,
        ): EncryptedSharePayload {
            val json = Json.encodeToString(payload.toDto())
            val encryptedData = encryptBytes(json.toByteArray(StandardCharsets.UTF_8), secretKey)
            val ivBytes = encryptedData.copyOfRange(0, IV_LENGTH_BYTES)
            val ciphertextBytes = encryptedData.copyOfRange(IV_LENGTH_BYTES, encryptedData.size)

            val base64Payload = Base64.getEncoder().encodeToString(ciphertextBytes)
            val base64Iv = Base64.getEncoder().encodeToString(ivBytes)
            val base64Salt = Base64.getEncoder().encodeToString(salt)
            val base64Key = Base64.getUrlEncoder().withoutPadding().encodeToString(key)
            return EncryptedSharePayload(
                base64Payload = base64Payload,
                base64Iv = base64Iv,
                base64Salt = base64Salt,
                base64Key = base64Key,
            )
        }

        private suspend fun uploadSharePayload(
            shareId: String,
            encrypted: EncryptedSharePayload,
            mediaPaths: MutableList<String>,
        ): Pair<String, String> {
            val result =
                functions
                    .getHttpsCallable("uploadSharedChat")
                    .call(
                        mapOf(
                            "shareId" to shareId,
                            "encryptedPayload" to encrypted.base64Payload,
                            "iv" to encrypted.base64Iv,
                            "encryptionVersion" to ENCRYPTION_VERSION,
                            "salt" to encrypted.base64Salt,
                            "mediaPaths" to mediaPaths,
                        ),
                    ).await()

            @Suppress("UNCHECKED_CAST")
            val data = result.data as Map<String, Any>
            val finalShareId = data["shareId"] as String
            val originalShareUrl = data["shareUrl"] as String
            val shareUrl = originalShareUrl.withOneTimeKey(encrypted.base64Key)
            return finalShareId to shareUrl
        }

        private suspend fun uploadEncryptedMedia(
            uris: List<String>,
            shareId: String,
            secretKey: SecretKeySpec,
            mediaPaths: MutableList<String>,
            mediaList: MutableList<com.browntowndev.enclave.domain.model.share.SharedMedia>,
        ): List<String> =
            uris.mapNotNull { uri ->
                val mediaId =
                    java.util.UUID
                        .randomUUID()
                        .toString()
                val bytes = studioRepository.readMediaBytes(uri) ?: return@mapNotNull null
                val encryptedBytes = encryptBytes(bytes, secretKey)
                val storagePath = "shared_chat_media/$shareId/$mediaId"
                val metadata =
                    StorageMetadata
                        .Builder()
                        .setContentType(ENCRYPTED_MEDIA_CONTENT_TYPE)
                        .build()
                storage.getReference(storagePath).putBytes(encryptedBytes, metadata).await()
                mediaPaths.add(storagePath)
                mediaList.add(
                    com.browntowndev.enclave.domain.model.share.SharedMedia(
                        id = mediaId,
                        mediaType = "IMAGE",
                        storagePath = storagePath,
                        originalMime = "image/jpeg",
                    ),
                )
                mediaId
            }

        private fun encryptBytes(
            data: ByteArray,
            secretKey: SecretKeySpec,
        ): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val iv = ByteArray(IV_LENGTH_BYTES)
            SecureRandom().nextBytes(iv)
            val spec = GCMParameterSpec(128, iv)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, spec)
            val ciphertext = cipher.doFinal(data)
            return iv + ciphertext
        }

        private fun decryptBytesWithIv(
            ciphertext: ByteArray,
            secretKey: SecretKeySpec,
            iv: ByteArray,
        ): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val spec = GCMParameterSpec(128, iv)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, spec)
            return cipher.doFinal(ciphertext)
        }

        private fun decryptBytes(
            encryptedBytes: ByteArray,
            secretKey: SecretKeySpec,
        ): ByteArray {
            require(encryptedBytes.size > IV_LENGTH_BYTES) { "Encrypted payload too short" }
            val iv = encryptedBytes.copyOfRange(0, IV_LENGTH_BYTES)
            val ciphertext = encryptedBytes.copyOfRange(IV_LENGTH_BYTES, encryptedBytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val spec = GCMParameterSpec(128, iv)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, spec)
            return cipher.doFinal(ciphertext)
        }

        private fun String.withOneTimeKey(base64Key: String): String {
            val encodedKey = URLEncoder.encode(base64Key, StandardCharsets.UTF_8.name())
            val baseUrl = substringBefore('#')
            return "$baseUrl#key=$encodedKey"
        }

        override suspend fun getSharedChat(
            shareId: String,
            decryptionKey: String?,
        ): SharedChat? =
            try {
                getSharedChatInternal(shareId, decryptionKey)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw UpstreamProviderException(e.message, e)
            }

        private suspend fun getSharedChatInternal(
            shareId: String,
            decryptionKey: String?,
        ): SharedChat? {
            val doc =
                firestore
                    .collection("shared_chats")
                    .document(shareId)
                    .get()
                    .await()

            if (!doc.exists()) return null

            val encryptedPayload = doc.getString("encryptedPayload")
            val ivString = doc.getString("iv")

            val payload =
                if (encryptedPayload != null && decryptionKey != null) {
                    try {
                        val keyBytes = Base64.getUrlDecoder().decode(decryptionKey)
                        val secretKey = SecretKeySpec(keyBytes, "AES")
                        val decryptedBytes =
                            if (!ivString.isNullOrEmpty()) {
                                val iv = Base64.getDecoder().decode(ivString)
                                val ciphertext = Base64.getDecoder().decode(encryptedPayload)
                                decryptBytesWithIv(ciphertext, secretKey, iv)
                            } else {
                                val encryptedBytes = Base64.getDecoder().decode(encryptedPayload)
                                decryptBytes(encryptedBytes, secretKey)
                            }
                        val json = String(decryptedBytes, StandardCharsets.UTF_8)
                        Json.decodeFromString<SharedChatDto>(json).toDomain()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        loggingPort.error(TAG, "Decryption failed", e)
                        null
                    }
                } else {
                    null
                }

            return payload
        }
    }
