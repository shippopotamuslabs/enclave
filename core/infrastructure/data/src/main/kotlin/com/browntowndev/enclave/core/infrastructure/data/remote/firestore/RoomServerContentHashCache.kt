package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.ServerContentHashEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.FirestoreSensitiveFieldRefMapping
import com.browntowndev.enclave.core.infrastructure.data.remote.ServerContentHashCache
import com.browntowndev.enclave.core.infrastructure.data.security.LibraryLegacyAadRegistry
import com.browntowndev.enclave.core.infrastructure.data.security.RoomFieldBinding
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceLockedException
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.sync.SyncExpectedFailureEmitter
import com.browntowndev.enclave.core.infrastructure.data.sync.syncOperationErrorType
import com.browntowndev.enclave.core.infrastructure.data.telemetry.expectedOrTransientRetry
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.util.toLowercaseHex
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import kotlinx.coroutines.CancellationException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Room-backed [ServerContentHashCache] (ENC-1393).
 *
 * The current Room value for a field is read through the existing typed
 * per-collection DAO get-by-id seams (no generic SQL reader); each collection
 * maps its server fields onto the entity properties the sync adapters write.
 * Local decrypt goes through [SensitivePersistenceSelfHealer.decryptForRead]
 * with the [FirestoreSensitiveFieldRefMapping] AAD ref hydration used, plus
 * the [LibraryLegacyAadRegistry] Room ref for the library-backed collections
 * whose stored values were re-encrypted under the Room owner. The decrypted
 * plaintext is reused only when its SHA3-256 hex equals the doc hash being
 * matched, so a Room value edited locally since hydration never shadows the
 * server value. Any failure — missing sidecar row, hash mismatch, missing
 * Room row, undecryptable or locked value — returns null so the caller
 * hydrates via the server exactly as before (fail-closed ENC-1387 behavior
 * is unchanged). Sidecar write/delete failures emit one bounded EXPECTED
 * outcome and never fail the apply that already landed.
 */
@Singleton
internal class RoomServerContentHashCache
    @Inject
    constructor(
        private val database: EnclaveDatabase,
        private val healer: SensitivePersistenceSelfHealer,
        private val emitter: SyncExpectedFailureEmitter,
    ) : ServerContentHashCache {
        override suspend fun localPlaintext(
            collectionPath: String,
            entityId: String,
            snakeField: String,
            serverField: String,
            docHash: String,
        ): String? =
            try {
                val recordedHash =
                    database.serverContentHashDao().getHash(collectionPath, entityId, serverField)
                        ?: return null
                if (recordedHash != docHash) return null
                val stored = storedValue(collectionPath, entityId, serverField)
                if (stored.isNullOrEmpty()) {
                    null
                } else {
                    val plaintext =
                        decryptLocal(collectionPath, entityId, snakeField, serverField, stored)
                            ?.takeIf { it.isNotEmpty() }
                            ?: return null
                    // Bind plaintext to hash: a Room value edited locally since
                    // hydration decrypts fine but no longer hashes to docHash.
                    if (sha3Hex(plaintext.toByteArray(Charsets.UTF_8)) == docHash) plaintext else null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SensitivePersistenceLockedException) {
                // Expected degradation while locked: DebugLog only, no outcome.
                DebugLog.w(TAG, "Vault locked; hydrating collection=$collectionPath field=$serverField via server", e)
                null
            } catch (e: Exception) {
                DebugLog.w(
                    TAG,
                    "Server content hash lookup failed collection=$collectionPath field=$serverField; hydrating via server",
                    e,
                )
                null
            }

        override suspend fun recordHashes(
            collectionPath: String,
            entityId: String,
            hashes: Map<String, String>,
            clearedServerFields: Collection<String>,
        ) {
            try {
                val dao = database.serverContentHashDao()
                hashes.forEach { (field, hash) ->
                    dao.upsert(ServerContentHashEntity(collectionPath, entityId, field, hash))
                }
                clearedServerFields.forEach { field ->
                    dao.deleteByTarget(collectionPath, entityId, field)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Non-fatal by design: the apply already landed, and the next
                // apply simply re-hydrates via the server.
                DebugLog.w(
                    TAG,
                    "Failed to record server content hashes collection=$collectionPath fields=${hashes.keys}",
                    e,
                )
                emitSidecarFailure(e)
            }
        }

        override suspend fun deleteEntityHashes(
            collectionPath: String,
            entityId: String,
        ) {
            try {
                database.serverContentHashDao().deleteByEntity(collectionPath, entityId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed to delete server content hashes collection=$collectionPath", e)
                emitSidecarFailure(e)
            }
        }

        /** One bounded EXPECTED outcome per sidecar failure; emission never rethrows (except cancellation). */
        private suspend fun emitSidecarFailure(failure: Exception) {
            try {
                emitter.emitExpectedFailure(
                    tag = TAG,
                    operationName = OPERATION_SERVER_CONTENT_HASH_SIDECAR,
                    errorType = failure.syncOperationErrorType().expectedOrTransientRetry(),
                    boundedMessage = "server_content_hash_sidecar_failure",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DebugLog.w(TAG, "Failed to emit server content hash sidecar outcome: ${e::class.simpleName}")
            }
        }

        private fun decryptLocal(
            collectionPath: String,
            entityId: String,
            snakeField: String,
            serverField: String,
            stored: String,
        ): String? {
            val mappingRef = FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collectionPath, snakeField)
            healer.decryptForRead(mappingRef, entityId, stored, "ROOM")?.let { return it }
            val (owner, roomField) = roomBinding(collectionPath, serverField) ?: return null
            return LibraryLegacyAadRegistry.decryptField(
                healer,
                RoomFieldBinding(owner, roomField, entityId),
                stored,
            )
        }

        /** Library-backed collections store values under Room refs that differ from the Firestore mapping ref. */
        private fun roomBinding(
            collectionPath: String,
            serverField: String,
        ): Pair<String, String>? =
            when (collectionPath) {
                "documents", "studio_gallery" ->
                    LibraryLegacyAadRegistry.ITEM_OWNER to
                        when (serverField) {
                            "json" -> "documentJson"
                            "mediaUri" -> "localUri"
                            "remoteThumbnailUrl" -> "remotePreviewUrl"
                            else -> serverField
                        }
                "studio_albums" -> LibraryLegacyAadRegistry.FOLDER_OWNER to serverField
                else -> null
            }

        private suspend fun storedValue(
            collectionPath: String,
            entityId: String,
            serverField: String,
        ): String? = valueReaders[collectionPath]?.invoke(entityId, serverField)

        private val valueReaders: Map<String, suspend (String, String) -> String?> =
            roomServerContentHashValueReaders(database)


        internal companion object {
            const val TAG = "ServerContentHashCache"

            /** SHA3-256 availability probed lazily once; absent means the cache never skips. */
            private val sha3_256Available: Boolean by lazy {
                runCatching { MessageDigest.getInstance("SHA3-256") }.isSuccess
            }

            /** Lowercase hex SHA3-256 of [bytes] (server definition), or null when unavailable. */
            internal fun sha3Hex(bytes: ByteArray): String? =
                if (!sha3_256Available) {
                    null
                } else {
                    MessageDigest.getInstance("SHA3-256").digest(bytes).toLowercaseHex()
                }
        }
    }

/**
 * Per-collection stored-value readers over the existing typed DAO
 * get-by-id seams. Each reader returns the Room column the sync
 * adapter writes for that server field, or null for unknown fields.
 */
internal fun roomServerContentHashValueReaders(
    database: EnclaveDatabase,
): Map<String, suspend (String, String) -> String?> =
    chatServerContentHashReaders(database) +
        messagesServerContentHashReaders(database) +
        visionTranscriptServerContentHashReaders(database) +
        messageFileWebServerContentHashReaders(database) +
        modelConfigServerContentHashReaders(database) +
        voiceProviderServerContentHashReaders(database) +
        mediaCredentialServerContentHashReaders(database) +
        albumGalleryServerContentHashReaders(database) +
        documentsServerContentHashReaders(database)


private fun chatServerContentHashReaders(
    database: EnclaveDatabase,
): Map<String, suspend (String, String) -> String?> =
    mapOf(

        "chats" to { entityId, serverField ->
            database.chatDao().getChatById(ChatId(entityId))?.let { chat ->
                if (serverField == "name") chat.name else null
            }
        },
        "chat_summaries" to { entityId, serverField ->
            database.chatSummaryDao().getSummaryForChatSync(ChatId(entityId))?.let { summary ->
                if (serverField == "content") summary.content else null
            }
        },
        "memories" to { entityId, serverField ->
            database.memoriesDao().getMemoryById(entityId)?.let { memory ->
                if (serverField == "content") memory.content else null
            }
        },
    )


private fun messagesServerContentHashReaders(
    database: EnclaveDatabase,
): Map<String, suspend (String, String) -> String?> =
    mapOf(

        "messages" to { entityId, serverField ->
            database.messageQueryDao().getMessageById(MessageId(entityId))?.message?.let { message ->
                when (serverField) {
                    "content" -> message.content
                    "imageUrisJson" -> message.imageUrisJson
                    "thinkingRaw" -> message.thinkingRaw
                    "artifactsJson" -> message.artifactsJson
                    "generatedMediaUrisJson" -> message.generatedMediaUrisJson
                    "generatedMediaAssetIdsJson" -> message.generatedMediaAssetIdsJson
                    "generatedMediaPromptsJson" -> message.generatedMediaPromptsJson
                    else -> null
                }
            }
        },
    )


private fun visionTranscriptServerContentHashReaders(
    database: EnclaveDatabase,
): Map<String, suspend (String, String) -> String?> =
    mapOf(

        "vision_analysis" to { entityId, serverField ->
            database.messageVisionAnalysisDao().getById(entityId)?.let { analysis ->
                when (serverField) {
                    "imageUri" -> analysis.imageUri
                    "promptText" -> analysis.promptText
                    "analysisText" -> analysis.analysisText
                    else -> null
                }
            }
        },
        "message_transcript_segments" to { entityId, serverField ->
            database.messageTranscriptSegmentDao().getById(entityId)?.let { segment ->
                if (serverField == "text") segment.text else null
            }
        },
    )


private fun messageFileWebServerContentHashReaders(
    database: EnclaveDatabase,
): Map<String, suspend (String, String) -> String?> =
    mapOf(

        "message_files" to { entityId, serverField ->
            database.messageFileDao().getById(entityId)?.let { file ->
                when (serverField) {
                    "name" -> file.name
                    "content" -> file.content
                    "remoteUrl" -> file.remoteUrl
                    "stagingRemoteUrl" -> file.stagingRemoteUrl
                    else -> null
                }
            }
        },
        "web_search_sources" to { entityId, serverField ->
            database.webSearchSourceDao().getById(entityId)?.let { source ->
                when (serverField) {
                    "title" -> source.title
                    "url" -> source.url
                    "content" -> source.content
                    else -> null
                }
            }
        },
    )


private fun modelConfigServerContentHashReaders(
    database: EnclaveDatabase,
): Map<String, suspend (String, String) -> String?> =
    mapOf(

        "api_model_configs" to { entityId, serverField ->
            database.apiModelConfigurationsDao().getById(ApiModelConfigurationId(entityId))?.let { config ->
                when (serverField) {
                    "displayName" -> config.displayName
                    "customHeaders" -> config.customHeaders
                    "systemPrompt" -> config.systemPrompt
                    else -> null
                }
            }
        },
        "local_model_configs" to { entityId, serverField ->
            database.localModelConfigurationsDao().getById(LocalModelConfigurationId(entityId))?.let { config ->
                when (serverField) {
                    "displayName" -> config.displayName
                    "systemPrompt" -> config.systemPrompt
                    else -> null
                }
            }
        },
    )


private fun voiceProviderServerContentHashReaders(
    database: EnclaveDatabase,
): Map<String, suspend (String, String) -> String?> =
    mapOf(

        "tts_providers" to { entityId, serverField ->
            database.ttsProviderDao().getTtsProvider(entityId)?.let { provider ->
                when (serverField) {
                    "displayName" -> provider.displayName
                    "voiceName" -> provider.voiceName
                    "modelName" -> provider.modelName
                    "baseUrl" -> provider.baseUrl
                    else -> null
                }
            }
        },
        "live_voice_providers" to { entityId, serverField ->
            database.liveVoiceProviderDao().getLiveVoiceProvider(entityId)?.let { provider ->
                when (serverField) {
                    "displayName" -> provider.displayName
                    "voiceName" -> provider.voiceName
                    "modelName" -> provider.modelName
                    "baseUrl" -> provider.baseUrl
                    else -> null
                }
            }
        },
    )


private fun mediaCredentialServerContentHashReaders(
    database: EnclaveDatabase,
): Map<String, suspend (String, String) -> String?> =
    mapOf(

        "media_providers" to { entityId, serverField ->
            database.mediaProviderDao().getMediaProvider(entityId)?.let { provider ->
                when (serverField) {
                    "displayName" -> provider.displayName
                    "modelName" -> provider.modelName
                    "baseUrl" -> provider.baseUrl
                    else -> null
                }
            }
        },
        "api_credentials" to { entityId, serverField ->
            database.apiCredentialsDao().getById(ApiCredentialsId(entityId))?.let { credentials ->
                when (serverField) {
                    "displayName" -> credentials.displayName
                    "baseUrl" -> credentials.baseUrl
                    else -> null
                }
            }
        },
    )


private fun albumGalleryServerContentHashReaders(
    database: EnclaveDatabase,
): Map<String, suspend (String, String) -> String?> =
    mapOf(

        "studio_albums" to { entityId, serverField ->
            database.libraryFolderDao().getFolderById(entityId)?.let { folder ->
                if (serverField == "name") folder.name else null
            }
        },
        "library_item_states" to { entityId, serverField ->
            database.libraryItemStateDao().getStateByItemId(entityId)?.let { state ->
                if (serverField == "stateJson") state.stateJson else null
            }
        },
        "studio_gallery" to { entityId, serverField ->
            database.libraryItemDao().getItemById(entityId)?.let { item ->
                when (serverField) {
                    "prompt" -> item.prompt
                    "mediaUri" -> item.localUri
                    "remoteUrl" -> item.remoteUrl
                    "remoteThumbnailUrl" -> item.remotePreviewUrl
                    "stagingRemoteUrl" -> item.stagingRemoteUrl
                    else -> null
                }
            }
        },
    )



private fun documentsServerContentHashReaders(
    database: EnclaveDatabase,
): Map<String, suspend (String, String) -> String?> =
    mapOf(

        "documents" to { entityId, serverField ->
            database.libraryItemDao().getItemById(entityId)?.let { item ->
                when (serverField) {
                    "json" -> item.documentJson
                    "title" -> item.title
                    "author" -> item.author
                    "remoteUrl" -> item.remoteUrl
                    "remotePreviewUrl" -> item.remotePreviewUrl
                    "extractedText" -> item.extractedText
                    else -> null
                }
            }
        },
    )

internal const val OPERATION_SERVER_CONTENT_HASH_SIDECAR: String = "cloud.sync.server_content_hash_sidecar"
