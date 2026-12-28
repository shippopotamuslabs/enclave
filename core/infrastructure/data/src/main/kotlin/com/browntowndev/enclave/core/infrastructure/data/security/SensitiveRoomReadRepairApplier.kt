package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ChatDao
import com.browntowndev.enclave.core.infrastructure.data.local.ChatSummaryDao
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageFileDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageVisionAnalysisDao
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceDao
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Writes ciphertext produced by read-side self-heal back to Room.
 * Callers depend on this sink so tests can capture repairs without the full applier.
 */
fun interface SensitiveRoomRepairSink {
    suspend fun apply(repairs: List<SensitiveRoomReadRepair>)
}

/**
 * Persists ciphertext produced during read-side self-heal ([SensitiveRoomReadRepair]) so plaintext
 * does not remain at rest once the vault is unlocked.
 *
 * Corpus, findings, and committed-prompt rows are loaded from [database] directly. Those DAO
 * bindings are encrypting decorators, and writing repairs back through them would encrypt twice.
 */
@Singleton
class SensitiveRoomReadRepairApplier
    // ENC-943 (LongParameterList, 17 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val chatDao: ChatDao,
        private val messageDao: MessageDao,
        private val messageFileDao: MessageFileDao,
        private val chatSummaryDao: ChatSummaryDao,
        private val memoriesDao: MemoriesDao,
        private val messageVisionAnalysisDao: MessageVisionAnalysisDao,
        private val webSearchSourceDao: WebSearchSourceDao,
        private val messageTranscriptSegmentDao: MessageTranscriptSegmentDao,
        private val libraryItemDao: LibraryItemDao,
        private val apiCredentialsDao: ApiCredentialsDao,
        private val apiModelConfigurationsDao: ApiModelConfigurationsDao,
        private val localModelConfigurationsDao: LocalModelConfigurationsDao,
        private val ttsProviderDao: TtsProviderDao,
        private val mediaProviderDao: MediaProviderDao,
        private val libraryFolderDao: LibraryFolderDao,
        private val database: EnclaveDatabase,
    ) : SensitiveRoomRepairSink {
        private val delegate =
            SensitiveRoomReadRepairApplierDelegate(
                chatDao = chatDao,
                messageDao = messageDao,
                messageFileDao = messageFileDao,
                chatSummaryDao = chatSummaryDao,
                memoriesDao = memoriesDao,
                messageVisionAnalysisDao = messageVisionAnalysisDao,
                webSearchSourceDao = webSearchSourceDao,
                messageTranscriptSegmentDao = messageTranscriptSegmentDao,
                apiCredentialsDao = apiCredentialsDao,
            )
        private val configDelegate =
            SensitiveRoomReadRepairApplierConfigDelegate(
                apiModelConfigurationsDao = apiModelConfigurationsDao,
                localModelConfigurationsDao = localModelConfigurationsDao,
                ttsProviderDao = ttsProviderDao,
                mediaProviderDao = mediaProviderDao,
                libraryFolderDao = libraryFolderDao,
                libraryItemDao = libraryItemDao,
                database = database,
            )

        private val ownerAppliers: Map<String, suspend (String, Map<String, String>) -> Unit> =
            mapOf(
                "ChatEntity" to delegate::applyChat,
                "MessageEntity" to delegate::applyMessage,
                "MessageFileEntity" to delegate::applyMessageFile,
                "ChatSummaryEntity" to delegate::applyChatSummary,
                "MemoriesEntity" to delegate::applyMemory,
                "MessageVisionAnalysisEntity" to delegate::applyVisionAnalysis,
                "WebSearchSourceEntity" to delegate::applyWebSearchSource,
                "MessageTranscriptSegmentEntity" to delegate::applyTranscriptSegment,
                "ApiCredentialsEntity" to delegate::applyApiCredentials,
                "ApiModelConfigurationEntity" to configDelegate::applyApiModelConfiguration,
                "LocalModelConfigurationEntity" to configDelegate::applyLocalModelConfiguration,
                "TtsProviderEntity" to configDelegate::applyTtsProvider,
                "MediaProviderEntity" to configDelegate::applyMediaProvider,
                "ProfileCorpusConversationEntity" to configDelegate::applyProfileCorpusConversation,
                "ProfileCorpusMessageEntity" to configDelegate::applyProfileCorpusMessage,
                "ProfileFindingsEntity" to configDelegate::applyProfileFindings,
                "MessageCommittedInferencePromptEntity" to configDelegate::applyCommittedPrompt,
            )

        override suspend fun apply(repairs: List<SensitiveRoomReadRepair>) {
            if (repairs.isEmpty()) return
            val grouped =
                repairs.groupBy { repair ->
                    "${repair.ref.owner}\u0000${repair.entityId}"
                }
            for ((_, group) in grouped) {
                val owner = group.first().ref.owner
                val entityId = group.first().entityId
                val fields = group.associate { it.ref.field to it.encryptedValue }
                val markForSync = group.any { it.markForSync }
                when (owner) {
                    LibraryLegacyAadRegistry.FOLDER_OWNER ->
                        configDelegate.applyLibraryFolder(entityId, fields, markForSync)
                    LibraryLegacyAadRegistry.ITEM_OWNER ->
                        configDelegate.applyLibraryItem(entityId, fields, markForSync)
                    else -> ownerAppliers[owner]?.invoke(entityId, fields)
                }
            }
        }
    }
