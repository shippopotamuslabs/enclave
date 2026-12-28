package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.core.infrastructure.data.FakeEnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageCommittedInferencePromptEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusConversationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileFindingsEntity
import com.browntowndev.enclave.core.infrastructure.data.local.messageDao
import com.browntowndev.enclave.core.infrastructure.data.repository.realReadRepairApplier
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.Date

@Tag("slow")
class SensitiveRoomReadRepairApplierTest {
    private lateinit var database: FakeEnclaveDatabase
    private lateinit var applier: SensitiveRoomReadRepairApplier

    @BeforeEach
    fun setUp() {
        database = FakeEnclaveDatabase()

        applier = database.realReadRepairApplier()
    }

    @Test
    @DisplayName("Scenario 1.1: Batching Repairs for Different Entity Owners")
    fun testBatchRepairsForDifferentOwners() =
        runTest {
            // Given: Seed Chat and ApiCredentials
            val chatId = ChatId("chat-1")
            val chatEntity =
                ChatEntity(
                    id = chatId,
                    name = "Old Chat Name",
                    created = Date(),
                    lastModified = Date(),
                    pinned = false,
                    pendingSync = 0,
                    updatedAt = 1000L,
                )
            database.chatDao().upsert(chatEntity)

            val credentialId = ApiCredentialsId("cred-1")
            val credEntity =
                ApiCredentialsEntity(
                    id = credentialId,
                    displayName = "Old Display Name",
                    provider = ApiProvider.OPENAI,
                    credentialAlias = "openai-main",
                    pendingSync = 0,
                    updatedAt = 1000L,
                )
            database.apiCredentialsDao().upsert(credEntity)

            // When: Execute repairs for both
            val repairs =
                listOf(
                    SensitiveRoomReadRepair(
                        ref = SensitiveFieldRef(owner = "ChatEntity", field = "name", boundary = PersistenceBoundary.ROOM),
                        entityId = chatId.value,
                        encryptedValue = "Repaired Chat Name",
                    ),
                    SensitiveRoomReadRepair(
                        ref = SensitiveFieldRef(owner = "ApiCredentialsEntity", field = "displayName", boundary = PersistenceBoundary.ROOM),
                        entityId = credentialId.value,
                        encryptedValue = "Repaired Display Name",
                    ),
                )
            applier.apply(repairs)

            // Then: Verify both entities were updated
            val updatedChat = database.chatDao().getChatById(chatId)
            assertNotNull(updatedChat)
            assertEquals("Repaired Chat Name", updatedChat?.name)
            assertEquals(1, updatedChat?.pendingSync)
            assertTrue(updatedChat!!.updatedAt > 1000L)

            val updatedCred = database.apiCredentialsDao().getById(credentialId)
            assertNotNull(updatedCred)
            assertEquals("Repaired Display Name", updatedCred?.displayName)
            assertEquals(1, updatedCred?.pendingSync)
            assertTrue(updatedCred!!.updatedAt > 1000L)
        }

    @Test
    @DisplayName("Scenario 1.2: Empty Batch Early-Exit")
    fun testEmptyBatchEarlyExit() =
        runTest {
            // Given: A seeded chat and no repairs
            val chatId = ChatId("chat-1")
            val chatEntity =
                ChatEntity(
                    id = chatId,
                    name = "Old Chat Name",
                    created = Date(),
                    lastModified = Date(),
                    pinned = false,
                    pendingSync = 0,
                    updatedAt = 1000L,
                )
            database.chatDao().upsert(chatEntity)

            // When: Applying an empty batch
            applier.apply(emptyList())

            // Then: The stored entity is completely unchanged
            val stored = database.chatDao().getChatById(chatId)
            assertNotNull(stored)
            assertEquals("Old Chat Name", stored?.name)
            assertEquals(0, stored?.pendingSync)
            assertEquals(1000L, stored?.updatedAt)
        }

    @Test
    @DisplayName("Scenario 1.3: Entity Missing from Database")
    fun testEntityMissingFromDatabase() =
        runTest {
            // Given: A repair referencing a non-existent entity ID
            val repairs =
                listOf(
                    SensitiveRoomReadRepair(
                        ref = SensitiveFieldRef(owner = "ChatEntity", field = "name", boundary = PersistenceBoundary.ROOM),
                        entityId = "missing-chat-id",
                        encryptedValue = "Repaired Name",
                    ),
                )

            // When/Then: apply should log and exit without throwing
            applier.apply(repairs)

            val chat = database.chatDao().getChatById(ChatId("missing-chat-id"))
            assertNull(chat)
        }

    @Test
    @DisplayName("Scenario 1.4: MessageEntity Multi-Field Repair")
    fun testMessageEntityMultiFieldRepair() =
        runTest {
            // Given: Seed a Chat and a Message
            val chatId = ChatId("chat-1")
            val chatEntity =
                ChatEntity(
                    id = chatId,
                    name = "Chat",
                    created = Date(),
                    lastModified = Date(),
                    pinned = false,
                )
            database.chatDao().upsert(chatEntity)

            val msgId = MessageId("msg-1")
            val message =
                MessageEntity(
                    id = msgId,
                    chatId = chatId,
                    content = "Old Content",
                    thinkingRaw = "Old Thinking",
                    imageUrisJson = "Old Image Uris",
                    role = Role.ASSISTANT,
                    pendingSync = 0,
                    updatedAt = 1000L,
                )
            database.messageDao().upsert(message)

            // When: Execute multiple repairs on the same MessageEntity
            val repairs =
                listOf(
                    SensitiveRoomReadRepair(
                        ref = SensitiveFieldRef(owner = "MessageEntity", field = "content", boundary = PersistenceBoundary.ROOM),
                        entityId = msgId.value,
                        encryptedValue = "Repaired Content",
                    ),
                    SensitiveRoomReadRepair(
                        ref = SensitiveFieldRef(owner = "MessageEntity", field = "thinkingRaw", boundary = PersistenceBoundary.ROOM),
                        entityId = msgId.value,
                        encryptedValue = "Repaired Thinking",
                    ),
                    SensitiveRoomReadRepair(
                        ref = SensitiveFieldRef(owner = "MessageEntity", field = "imageUrisJson", boundary = PersistenceBoundary.ROOM),
                        entityId = msgId.value,
                        encryptedValue = "Repaired Image Uris",
                    ),
                )
            applier.apply(repairs)

            // Then: All fields are updated in a single run
            val updatedRow = database.messageDao().getMessageById(msgId)
            assertNotNull(updatedRow)
            val updated = updatedRow!!.message
            assertEquals("Repaired Content", updated.content)
            assertEquals("Repaired Thinking", updated.thinkingRaw)
            assertEquals("Repaired Image Uris", updated.imageUrisJson)
            assertEquals(1, updated.pendingSync)
            assertTrue(updated.updatedAt > 1000L)
        }

    @Test
    @DisplayName("Scenario 1.5: Ignored Field Handling")
    fun testIgnoredFieldHandling() =
        runTest {
            // Given: Seed Chat and Message
            val chatId = ChatId("chat-1")
            val chatEntity =
                ChatEntity(
                    id = chatId,
                    name = "Chat",
                    created = Date(),
                    lastModified = Date(),
                    pinned = false,
                )
            database.chatDao().upsert(chatEntity)

            val msgId = MessageId("msg-1")
            val message =
                MessageEntity(
                    id = msgId,
                    chatId = chatId,
                    content = "Old Content",
                    role = Role.ASSISTANT,
                    pendingSync = 0,
                    updatedAt = 1000L,
                )
            database.messageDao().upsert(message)

            // When: Execute repair on an unmapped field
            val repairs =
                listOf(
                    SensitiveRoomReadRepair(
                        ref = SensitiveFieldRef(owner = "MessageEntity", field = "nonexistentField", boundary = PersistenceBoundary.ROOM),
                        entityId = msgId.value,
                        encryptedValue = "Repaired Value",
                    ),
                )
            applier.apply(repairs)

            // Then: Entity is not modified
            val updatedRow = database.messageDao().getMessageById(msgId)
            assertNotNull(updatedRow)
            val updated = updatedRow!!.message
            assertEquals("Old Content", updated.content)
            assertEquals(0, updated.pendingSync)
            assertEquals(1000L, updated.updatedAt)
        }

    @Test
    @DisplayName("Scenario 1.6: Security Rollback on DB Write Failure")
    fun testSecurityRollbackOnDbWriteFailure() =
        runTest {
            // Given: Seed Chat and Message
            val chatId = ChatId("chat-1")
            val chatEntity =
                ChatEntity(
                    id = chatId,
                    name = "Chat",
                    created = Date(),
                    lastModified = Date(),
                    pinned = false,
                )
            database.chatDao().upsert(chatEntity)

            val msgId = MessageId("msg-1")
            val message =
                MessageEntity(
                    id = msgId,
                    chatId = chatId,
                    content = "Old Content",
                    role = Role.ASSISTANT,
                    pendingSync = 0,
                    updatedAt = 1000L,
                )
            database.messageDao().upsert(message)

            // MessageDao whose command delegate throws on update (write failure)
            val realCommands = database.messageCommandDao()
            val throwingCommands =
                object : com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageCommandDao by realCommands {
                    override suspend fun update(messageEntity: MessageEntity): Unit = throw RuntimeException("Database write failure")
                }
            val spiedMessageDao =
                com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageDao(
                    query = database.messageQueryDao(),
                    command = throwingCommands,
                    syncCommand = database.messageSyncCommandDao(),
                    persist =
                        com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageDaoPersist(
                            database = database,
                            commands = throwingCommands,
                            syncCommands = database.messageSyncCommandDao(),
                        ),
                )

            val errorApplier =
                SensitiveRoomReadRepairApplier(
                    chatDao = database.chatDao(),
                    messageDao = spiedMessageDao,
                    messageFileDao = database.messageFileDao(),
                    chatSummaryDao = database.chatSummaryDao(),
                    memoriesDao = database.memoriesDao(),
                    messageVisionAnalysisDao = database.messageVisionAnalysisDao(),
                    webSearchSourceDao = database.webSearchSourceDao(),
                    messageTranscriptSegmentDao = database.messageTranscriptSegmentDao(),
                    libraryItemDao = database.libraryItemDao(),
                    apiCredentialsDao = database.apiCredentialsDao(),
                    apiModelConfigurationsDao = database.apiModelConfigurationsDao(),
                    localModelConfigurationsDao = database.localModelConfigurationsDao(),
                    ttsProviderDao = database.ttsProviderDao(),
                    mediaProviderDao = database.mediaProviderDao(),
                    libraryFolderDao = database.libraryFolderDao(),
                    database = database,
                )

            // When/Then: apply throws exception and database state is not updated
            val repairs =
                listOf(
                    SensitiveRoomReadRepair(
                        ref = SensitiveFieldRef(owner = "MessageEntity", field = "content", boundary = PersistenceBoundary.ROOM),
                        entityId = msgId.value,
                        encryptedValue = "Repaired Content",
                    ),
                )

            assertThrows<RuntimeException> {
                errorApplier.apply(repairs)
            }

            // Verify that database content remains unchanged
            val originalRow = database.messageDao().getMessageById(msgId)
            assertNotNull(originalRow)
            assertEquals("Old Content", originalRow!!.message.content)
        }

    @Test
    fun apply_rewritesCorpusFindingsAndCommittedPromptFields() =
        runTest {
            database.profileCorpusDao().insertConversation(
                ProfileCorpusConversationEntity(
                    id = "conv-1",
                    corpusRunId = "run-1",
                    externalId = "ext-1",
                    title = "plain title",
                    provider = "CHATGPT",
                    createdAtMs = 1L,
                    userTokenCount = 1,
                    assistantTokenCount = 1,
                    messageCount = 1,
                    userMessageCount = 1,
                    embeddingSeedText = "plain seed",
                ),
            )
            database.profileFindingsDao().insert(
                ProfileFindingsEntity(
                    id = "finding-1",
                    corpusRunId = "run-1",
                    category = "PATTERN",
                    content = "plain finding",
                ),
            )
            val messageId = MessageId("prompt-msg")
            database.chatDao().upsert(
                ChatEntity(
                    id = ChatId("prompt-chat"),
                    name = "Chat",
                    created = Date(),
                    lastModified = Date(),
                    pinned = false,
                ),
            )
            database.messageCommandDao().upsert(
                MessageEntity(
                    id = messageId,
                    chatId = ChatId("prompt-chat"),
                    role = Role.USER,
                    content = "seed",
                ),
            )
            database.messageCommittedInferencePromptDao().insertOrUpdate(
                MessageCommittedInferencePromptEntity(
                    messageId = messageId,
                    inferenceContent = "plain prompt",
                    updatedAt = 1L,
                ),
            )

            applier.apply(
                listOf(
                    SensitiveRoomReadRepair(
                        ref =
                            SensitiveFieldRef(
                                owner = "ProfileCorpusConversationEntity",
                                field = "title",
                                boundary = PersistenceBoundary.ROOM,
                            ),
                        entityId = "conv-1",
                        encryptedValue = "PCENC:v1:aes-gcm:title",
                    ),
                    SensitiveRoomReadRepair(
                        ref =
                            SensitiveFieldRef(
                                owner = "ProfileFindingsEntity",
                                field = "content",
                                boundary = PersistenceBoundary.ROOM,
                            ),
                        entityId = "finding-1",
                        encryptedValue = "PCENC:v1:aes-gcm:finding",
                    ),
                    SensitiveRoomReadRepair(
                        ref =
                            SensitiveFieldRef(
                                owner = "MessageCommittedInferencePromptEntity",
                                field = "inferenceContent",
                                boundary = PersistenceBoundary.ROOM,
                            ),
                        entityId = messageId.value,
                        encryptedValue = "PCENC:v1:aes-gcm:prompt",
                    ),
                ),
            )

            assertEquals("PCENC:v1:aes-gcm:title", database.profileCorpusDao().getConversationById("conv-1")?.title)
            assertEquals("plain seed", database.profileCorpusDao().getConversationById("conv-1")?.embeddingSeedText)
            assertEquals("PCENC:v1:aes-gcm:finding", database.profileFindingsDao().getById("finding-1")?.content)
            assertEquals(
                "PCENC:v1:aes-gcm:prompt",
                database.messageCommittedInferencePromptDao().getByMessageId(messageId)?.inferenceContent,
            )
        }

    @Test
    fun `apply writes library folder and item repairs respecting markForSync`() =
        runTest {
            val folderDao = database.libraryFolderDao()
            val itemDao = database.libraryItemDao()
            folderDao.upsertFolder(
                id = "folder-legacy",
                name = "old-folder",
                segment = "MEDIA",
                createdAt = 100L,
                updatedAt = 500L,
                pendingSync = 0,
                deleted = false,
            )
            folderDao.upsertFolder(
                id = "folder-plain",
                name = "plain-folder",
                segment = "MEDIA",
                createdAt = 100L,
                updatedAt = 500L,
                pendingSync = 0,
                deleted = false,
            )
            itemDao.insertItem(
                LibraryItemEntity(
                    id = "item-legacy",
                    title = "old-title",
                    mimeType = "application/pdf",
                    segment = "DOCUMENTS",
                    sourceKind = "DOCGEN",
                    documentJson = "old-json",
                    createdAt = 100L,
                    modifiedAt = 500L,
                    updatedAt = 500L,
                    pendingSync = 0,
                ),
            )
            itemDao.insertItem(
                LibraryItemEntity(
                    id = "item-plain",
                    title = "plain-title",
                    mimeType = "application/pdf",
                    segment = "DOCUMENTS",
                    sourceKind = "DOCGEN",
                    createdAt = 100L,
                    modifiedAt = 500L,
                    updatedAt = 500L,
                    pendingSync = 0,
                ),
            )

            applier.apply(
                listOf(
                    SensitiveRoomReadRepair(
                        ref = SensitiveFieldRef("LibraryFolderEntity", "name", PersistenceBoundary.ROOM),
                        entityId = "folder-legacy",
                        encryptedValue = "PCENC:v1:aes-gcm:folder-legacy",
                        markForSync = false,
                    ),
                    SensitiveRoomReadRepair(
                        ref = SensitiveFieldRef("LibraryFolderEntity", "name", PersistenceBoundary.ROOM),
                        entityId = "folder-plain",
                        encryptedValue = "PCENC:v1:aes-gcm:folder-plain",
                        markForSync = true,
                    ),
                    SensitiveRoomReadRepair(
                        ref = SensitiveFieldRef("LibraryItemEntity", "documentJson", PersistenceBoundary.ROOM),
                        entityId = "item-legacy",
                        encryptedValue = "PCENC:v1:aes-gcm:json",
                        markForSync = false,
                    ),
                    SensitiveRoomReadRepair(
                        ref = SensitiveFieldRef("LibraryItemEntity", "title", PersistenceBoundary.ROOM),
                        entityId = "item-plain",
                        encryptedValue = "PCENC:v1:aes-gcm:title",
                        markForSync = true,
                    ),
                ),
            )

            val legacyFolder = folderDao.getFolderById("folder-legacy")
            assertEquals("PCENC:v1:aes-gcm:folder-legacy", legacyFolder?.name)
            assertEquals(0, legacyFolder?.pendingSync)
            assertEquals(500L, legacyFolder?.updatedAt)

            val plainFolder = folderDao.getFolderById("folder-plain")
            assertEquals("PCENC:v1:aes-gcm:folder-plain", plainFolder?.name)
            assertEquals(1, plainFolder?.pendingSync)

            val legacyItem = itemDao.getItemById("item-legacy")
            assertEquals("PCENC:v1:aes-gcm:json", legacyItem?.documentJson)
            assertEquals(0, legacyItem?.pendingSync)
            assertEquals(500L, legacyItem?.updatedAt)

            val plainItem = itemDao.getItemById("item-plain")
            assertEquals("PCENC:v1:aes-gcm:title", plainItem?.title)
            assertEquals(1, plainItem?.pendingSync)
        }
}
