package com.browntowndev.enclave.core.infrastructure.data.repository

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseExtension
import com.browntowndev.enclave.core.infrastructure.data.local.InMemoryEnclaveDatabaseTest
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LiveVoiceProviderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageCommittedInferencePromptEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileAnalysisRunEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusConversationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusMessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileFindingsEntity
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.core.infrastructure.data.local.messageDao
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncStateStore
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testEmbeddingRegenerationCoordinator
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.sync.EmbeddingRegenerationCoordinator
import com.browntowndev.enclave.core.infrastructure.data.sync.PendingWork
import com.browntowndev.enclave.core.infrastructure.data.sync.SearchToolSettingsSyncQueue
import com.browntowndev.enclave.core.testing.FakeCacCredentialPort
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.io.File
import java.util.Date

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(RobolectricExtension::class, InMemoryEnclaveDatabaseExtension::class)
@Tag("slow")
class CleanupRepositoryImplTest : InMemoryEnclaveDatabaseTest() {
    private lateinit var context: Context
    private lateinit var database: EnclaveDatabase
    private lateinit var apiKeyManager: ApiKeyManager
    private lateinit var syncTrigger: RecordingCloudSyncTrigger
    private lateinit var preferencesDataStore: InMemoryPreferencesDataStore
    private lateinit var searchToolSettingsSyncQueue: SearchToolSettingsSyncQueue
    private lateinit var studioRepository: FakeStudioPort
    private lateinit var cleanupRepository: CleanupRepositoryImpl
    private lateinit var embeddingCoordinator: EmbeddingRegenerationCoordinator
    private lateinit var cacCredentialPort: FakeCacCredentialPort

    @BeforeEach
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database =
            currentInMemoryEnclaveDatabase()
        // Unconfined sync scope so ApiKeyManager's pending-sync bookkeeping lands immediately.
        apiKeyManager = testApiKeyManager(context, CoroutineScope(Dispatchers.Unconfined), "cleanup_repository_test_prefs")
        syncTrigger = RecordingCloudSyncTrigger()
        preferencesDataStore = InMemoryPreferencesDataStore()
        searchToolSettingsSyncQueue = SearchToolSettingsSyncQueue(preferencesDataStore, CoroutineScope(Dispatchers.Unconfined))
        studioRepository = FakeStudioPort()
        embeddingCoordinator = testEmbeddingRegenerationCoordinator()
        cacCredentialPort = FakeCacCredentialPort()
        cleanupRepository =
            CleanupRepositoryImpl(
                context = context,
                database = database,
                apiKeyManager = apiKeyManager,
                syncTrigger = syncTrigger,
                preferencesDataStore = preferencesDataStore,
                searchToolSettingsSyncQueue = searchToolSettingsSyncQueue,
                studioRepository = studioRepository,
                embeddingRegenerationCoordinator = embeddingCoordinator,
                cacCredentialPort = cacCredentialPort,
            )
    }

    private suspend fun seedChat() {
        database.chatDao().upsert(
            ChatEntity(
                id = ChatId("chat-1"),
                name = "Chat",
                created = Date(),
                lastModified = Date(),
                pinned = false,
            ),
        )
    }

    private suspend fun seedLocalModel() {
        database.localModelsDao().upsert(
            LocalModelEntity(
                id = LocalModelId("model-1"),
                modelFileFormat = ModelFileFormat.GGUF,
                huggingFaceModelName = "hf/model",
                remoteFilename = "model.gguf",
                localFilename = "model.gguf",
                sha256 = "abc",
                sizeInBytes = 1L,
            ),
        )
    }

    private suspend fun seedApiCredentials() {
        database.apiCredentialsDao().insert(
            ApiCredentialsEntity(
                id =
                    com.browntowndev.enclave.domain.model.config
                        .ApiCredentialsId("cred-1"),
                displayName = "Creds",
                provider = ApiProvider.OPENAI,
                credentialAlias = "alias-1",
            ),
        )
    }

    /** Saves the three enrolled search values (ENC-557: stored locally, never queued for sync). */
    private suspend fun seedSearchKeys() {
        apiKeyManager.save(ApiKeyManager.TAVILY_SEARCH_ALIAS, "tavily-key")
        apiKeyManager.save(ApiKeyManager.EXA_SEARCH_ALIAS, "exa-key")
        apiKeyManager.save(ApiKeyManager.X_SEARCH_ALIAS, "x-key")
        apiKeyManager.claimPending()
    }

    private suspend fun seedNonSearchByokKeys() {
        apiKeyManager.save("api-openai", "sk-openai")
        apiKeyManager.save("tts-1", "sk-tts")
        apiKeyManager.save("media-1", "sk-media")
        apiKeyManager.save("live_voice-1", "sk-live")
    }

    private suspend fun seedExtendedTables() {
        database.messageDao().upsert(
            MessageEntity(
                id = MessageId("msg-prompt"),
                chatId = ChatId("chat-1"),
                role = Role.USER,
                messageState = MessageState.COMPLETE,
                content = "hi",
                createdAt = 1000L,
            ),
        )
        database.messageCommittedInferencePromptDao().insertOrUpdate(
            MessageCommittedInferencePromptEntity(
                messageId = MessageId("msg-prompt"),
                inferenceContent = "secret prompt",
                updatedAt = 1000L,
            ),
        )
        database.profileCorpusDao().insertConversation(
            ProfileCorpusConversationEntity(
                id = "conv-1",
                corpusRunId = "run-1",
                externalId = "ext-1",
                title = "Imported Chat",
                provider = "CHATGPT",
                createdAtMs = 1000L,
                userTokenCount = 10,
                assistantTokenCount = 10,
                messageCount = 1,
                userMessageCount = 1,
                embeddingSeedText = "seed",
            ),
        )
        database.profileCorpusDao().insertMessages(
            listOf(
                ProfileCorpusMessageEntity(
                    id = "pmsg-1",
                    conversationId = "conv-1",
                    corpusRunId = "run-1",
                    role = "user",
                    content = "private corpus message",
                    createdAtMs = 1000L,
                    orderIndex = 0,
                ),
            ),
        )
        database.profileFindingsDao().insert(
            ProfileFindingsEntity(
                id = "finding-1",
                corpusRunId = "run-1",
                category = "bio",
                content = "finding",
            ),
        )
        database.profileAnalysisRunDao().upsert(
            ProfileAnalysisRunEntity(
                corpusRunId = "run-1",
                configId = "cfg-1",
                status = "DONE",
            ),
        )
        database.telemetryEventDao().insert(
            TelemetryEventEntity(
                id = "tel-1",
                eventType = "INFERENCE",
                timestampMs = 1000L,
                severity = "INFO",
                payloadJson = "{}",
            ),
        )
        database.liveVoiceProviderDao().upsertLiveVoiceProvider(
            LiveVoiceProviderEntity(
                id = "lv-1",
                displayName = "Gemini Live",
                provider = ApiProvider.GOOGLE,
                voiceName = "Puck",
                credentialAlias = "live_voice-1",
            ),
        )
    }

    private fun seedLocalMediaFiles(): List<File> {
        val chatImagesDir = File(context.filesDir, "chat-images").apply { mkdirs() }
        val chatImage = File(chatImagesDir, "chat-image-1.png").apply { writeText("img") }
        val studioFile = File(context.filesDir, "studio_123.png").apply { writeText("studio") }
        val ephemeralDir = File(context.cacheDir, "studio_ephemeral").apply { mkdirs() }
        val ephemeralFile = File(ephemeralDir, "ephemeral_1.png").apply { writeText("ephemeral") }
        return listOf(chatImage, studioFile, ephemeralFile)
    }

    private fun assertSearchKeysDeleted() {
        assertNull(apiKeyManager.get(ApiKeyManager.TAVILY_SEARCH_ALIAS))
        assertNull(apiKeyManager.get(ApiKeyManager.EXA_SEARCH_ALIAS))
        assertNull(apiKeyManager.get(ApiKeyManager.X_SEARCH_ALIAS))
    }

    @Test
    fun `clearAllData wipes everything including models extended tables all BYOK keys media and sync state`() =
        runTest {
            seedChat()
            seedLocalModel()
            seedApiCredentials()
            seedSearchKeys()
            seedNonSearchByokKeys()
            seedExtendedTables()
            apiKeyManager.save(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS, "cac-secret")
            cacCredentialPort.saveCacMcpPassword("cac-secret")
            val mediaFiles = seedLocalMediaFiles()
            searchToolSettingsSyncQueue.markPendingSync()
            val syncStateStore = FirestoreSyncStateStore(preferencesDataStore)
            syncStateStore.setActiveOwnerUid("user-1")
            syncStateStore.setLastAppliedSequence("user-1", 42L)
            preferencesDataStore.edit { prefs ->
                prefs[stringPreferencesKey("vault_local_salt")] = "salt"
                prefs[stringPreferencesKey("vault_local_verification")] = "verification"
                prefs[stringPreferencesKey("vault_local_wrapped_dek")] = "wrapped-dek"
            }
            assertTrue(apiKeyManager.getClaimedSyncAliases().isEmpty())

            cleanupRepository.clearAllData()

            assertTrue(
                database
                    .chatDao()
                    .getAllChats()
                    .first()
                    .isEmpty(),
            )
            assertTrue(database.localModelsDao().getAll().isEmpty())
            assertTrue(database.apiCredentialsDao().getAll().isEmpty())
            assertTrue(database.liveVoiceProviderDao().getLiveVoiceProvidersSync().isEmpty())
            assertTrue(database.profileCorpusDao().getConversationsForRun("run-1").isEmpty())
            assertTrue(database.profileCorpusDao().getMessagesForConversation("conv-1").isEmpty())
            assertTrue(database.profileFindingsDao().getAll("run-1").isEmpty())
            assertNull(database.profileAnalysisRunDao().getByRunId("run-1"))
            assertEquals(0, database.telemetryEventDao().getCount())
            assertNull(database.messageCommittedInferencePromptDao().getByMessageId(MessageId("msg-prompt")))
            assertSearchKeysDeleted()
            assertNull(apiKeyManager.get("api-openai"))
            assertNull(apiKeyManager.get("tts-1"))
            assertNull(apiKeyManager.get("media-1"))
            assertNull(apiKeyManager.get("live_voice-1"))
            assertNull(apiKeyManager.get(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS))
            assertEquals(1, cacCredentialPort.wipeCallCount)
            assertNull(cacCredentialPort.storedPassword)
            assertTrue(apiKeyManager.getClaimedSyncAliases().isEmpty())
            assertTrue(apiKeyManager.getClaimedDeleteAliases().isEmpty())
            assertFalse(searchToolSettingsSyncQueue.hasInFlightLocalEdit())
            assertEquals(1, syncTrigger.cancelAllSyncWorkCalls)
            assertEquals(1, studioRepository.clearInMemoryCachesCallCount)
            mediaFiles.forEach { assertFalse(it.exists(), "Expected ${it.absolutePath} to be deleted") }
            assertNull(syncStateStore.activeOwnerUid())
            val remainingPrefs = preferencesDataStore.data.first()
            assertNull(remainingPrefs[stringPreferencesKey("vault_local_salt")])
            assertNull(remainingPrefs[stringPreferencesKey("vault_local_verification")])
            assertNull(remainingPrefs[stringPreferencesKey("vault_local_wrapped_dek")])
            assertEquals(0L, syncStateStore.lastAppliedSequence("user-1"))
        }

    @Test
    fun `clearUserContent wipes chats profile corpus media and search keys but preserves models`() =
        runTest {
            seedChat()
            seedLocalModel()
            seedSearchKeys()
            seedExtendedTables()
            val mediaFiles = seedLocalMediaFiles()
            // ENC-557: enrolled search saves never enter the sync queue.
            assertTrue(apiKeyManager.getClaimedSyncAliases().isEmpty())

            cleanupRepository.clearUserContent()

            assertTrue(
                database
                    .chatDao()
                    .getAllChats()
                    .first()
                    .isEmpty(),
            )
            assertTrue(database.profileCorpusDao().getConversationsForRun("run-1").isEmpty())
            assertTrue(database.profileFindingsDao().getAll("run-1").isEmpty())
            assertNull(database.profileAnalysisRunDao().getByRunId("run-1"))
            assertEquals(0, database.telemetryEventDao().getCount())
            assertNull(database.messageCommittedInferencePromptDao().getByMessageId(MessageId("msg-prompt")))
            // clearUserData was NOT run: the local models table survives.
            assertEquals(1, database.localModelsDao().getAll().size)
            assertSearchKeysDeleted()
            assertTrue(apiKeyManager.getClaimedSyncAliases().isEmpty())
            assertTrue(apiKeyManager.getClaimedDeleteAliases().isEmpty())
            assertEquals(1, studioRepository.clearInMemoryCachesCallCount)
            mediaFiles.forEach { assertFalse(it.exists(), "Expected ${it.absolutePath} to be deleted") }
        }

    @Test
    fun `deleteAllArtifacts deletes documents and triggers cloud purge`() =
        runTest {
            seedChat()
            database.messageDao().upsert(
                MessageEntity(
                    id = MessageId("msg-1"),
                    chatId = ChatId("chat-1"),
                    role = Role.USER,
                    messageState = MessageState.COMPLETE,
                    content = "hi",
                    createdAt = 1000L,
                ),
            )
            database.libraryItemDao().insertItem(
                LibraryItemEntity(
                    id = "doc-1",
                    title = "Doc",
                    mimeType = "application/json",
                    segment = "DOCUMENTS",
                    sourceKind = "DOCGEN",
                    syncStatus = "UPLOADED",
                    messageId = MessageId("msg-1"),
                    documentJson = "{}",
                ),
            )
            database.libraryItemDao().insertItem(
                LibraryItemEntity(
                    id = "cac-1",
                    title = "CAC Doc",
                    mimeType = "text/html",
                    segment = "DOCUMENTS",
                    sourceKind = "CAC",
                    sessionId = "sess-1",
                ),
            )

            cleanupRepository.deleteAllArtifacts()

            assertNull(database.libraryItemDao().getItemById("doc-1"))
            // Hard-delete leaves no tombstone row in SQLite that sync could re-upload.
            assertTrue(
                database.libraryItemSyncDao().getAllPendingDeletions().isEmpty(),
            )
            assertEquals("cac-1", database.libraryItemDao().getItemById("cac-1")?.id)
            assertEquals(1, syncTrigger.triggerCloudArtifactsPurgeCalls)
            // Neither clearUserData nor clearUserContent ran: the chat survives.
            assertEquals(
                1,
                database
                    .chatDao()
                    .getAllChats()
                    .first()
                    .size,
            )
        }

    // Characterization pins (ENC-785 slice 2): behavior below predates the
    // DAO-dispatcher unwrap and must survive it unchanged.

    @Tag("characterization")
    @Test
    fun `clearAllData clears pending embedding regeneration`() =
        runTest {
            embeddingCoordinator.markFailed(
                PendingWork(messageIds = listOf("msg-1"), memoryIds = emptyList(), documentIds = emptyList()),
            )
            assertTrue(embeddingCoordinator.hasPendingWork())

            cleanupRepository.clearAllData()

            assertFalse(embeddingCoordinator.hasPendingWork())
        }

    @Tag("characterization")
    @Test
    fun `clearUserContent preserves non-search keys sync state and does not cancel sync work`() =
        runTest {
            seedChat()
            seedNonSearchByokKeys()
            val syncStateStore = FirestoreSyncStateStore(preferencesDataStore)
            syncStateStore.setActiveOwnerUid("user-1")

            cleanupRepository.clearUserContent()

            // Only the search keys are deleted; other BYOK keys survive.
            assertEquals("sk-openai", apiKeyManager.get("api-openai"))
            assertEquals("sk-tts", apiKeyManager.get("tts-1"))
            // No sync cancellation, purge, or sync-state wipe.
            assertEquals(0, syncTrigger.cancelAllSyncWorkCalls)
            assertEquals(0, syncTrigger.triggerCloudArtifactsPurgeCalls)
            assertEquals("user-1", syncStateStore.activeOwnerUid())
        }

    @Tag("characterization")
    @Test
    fun `deleteAllArtifacts passes now as purge cutoff after deleting documents and leaves other state`() =
        runTest {
            seedChat()
            database.messageDao().upsert(
                MessageEntity(
                    id = MessageId("msg-1"),
                    chatId = ChatId("chat-1"),
                    role = Role.USER,
                    messageState = MessageState.COMPLETE,
                    content = "hi",
                    createdAt = 1000L,
                ),
            )
            database.libraryItemDao().insertItem(
                LibraryItemEntity(
                    id = "doc-1",
                    title = "Doc",
                    mimeType = "application/json",
                    segment = "DOCUMENTS",
                    sourceKind = "DOCGEN",
                    messageId = MessageId("msg-1"),
                    documentJson = "{}",
                ),
            )
            val mediaFiles = seedLocalMediaFiles()
            var documentPresentAtPurge: Boolean? = null
            syncTrigger.onCloudArtifactsPurge = {
                documentPresentAtPurge =
                    runBlocking { database.libraryItemDao().getItemById("doc-1") } != null
            }

            val before = System.currentTimeMillis()
            cleanupRepository.deleteAllArtifacts()
            val after = System.currentTimeMillis()

            assertEquals(1, syncTrigger.purgeCutoffs.size)
            assertTrue(
                syncTrigger.purgeCutoffs.single() in before..after,
                "Expected purge cutoff within [$before, $after], was ${syncTrigger.purgeCutoffs.single()}",
            )
            // Ordering pin: the local documents are already deleted when the
            // cloud purge is triggered.
            assertEquals(false, documentPresentAtPurge)
            // Nothing else is touched: chats, media files, studio caches survive.
            assertEquals(
                1,
                database
                    .chatDao()
                    .getAllChats()
                    .first()
                    .size,
            )
            mediaFiles.forEach { assertTrue(it.exists(), "Expected ${it.absolutePath} to survive") }
            assertEquals(0, studioRepository.clearInMemoryCachesCallCount)
        }
}
