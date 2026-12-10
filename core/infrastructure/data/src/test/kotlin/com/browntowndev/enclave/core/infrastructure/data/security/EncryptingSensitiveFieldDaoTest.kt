package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusConversationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusMessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileFindingsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileFindingsEntity
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EncryptingSensitiveFieldDaoTest {
    private val loggingPort = FakeLoggingPort()

    @Test
    fun corpusInsertStoresCiphertextAndReadReturnsPlaintext() =
        runTest {
            val delegate = StoringProfileCorpusDao()
            val dao = EncryptingProfileCorpusDao(delegate, healer(unlocked = true), NoopRepairSink)
            dao.insertConversation(conversation(title = "Imported cats", seed = "Imported cats secret seed"))
            dao.insertMessages(listOf(message(content = "the secret feline")))

            val storedConversation = delegate.conversations.single()
            val storedMessage = delegate.messages.single()
            assertTrue(storedConversation.title.startsWith("PCENC:v1:aes-gcm:"))
            assertFalse(storedConversation.title.contains("Imported cats"))
            assertFalse(storedConversation.embeddingSeedText.contains("secret seed"))
            assertFalse(storedMessage.content.contains("feline"))
            assertEquals("CHATGPT", storedConversation.provider)

            val loaded = dao.getConversationsForRun("run-1").single()
            assertEquals("Imported cats", loaded.title)
            assertEquals("Imported cats secret seed", loaded.embeddingSeedText)
            assertEquals("the secret feline", dao.getMessagesForConversation("conv-1").single().content)
        }

    @Test
    fun corpusSearchMatchesDecryptedTitleAndUserContent() =
        runTest {
            val delegate = StoringProfileCorpusDao()
            val dao = EncryptingProfileCorpusDao(delegate, healer(unlocked = true), NoopRepairSink)
            dao.insertConversation(conversation(title = "Imported cats", seed = "seed").copy(selectedForAnalysis = true))
            dao.insertMessages(listOf(message(content = "the secret feline")))

            val matches = dao.searchSelectedConversations("run-1", "%feline%", limit = 5)

            assertEquals(listOf("conv-1"), matches.map { it.id })
            assertTrue(dao.searchSelectedConversations("run-1", "%nope%", limit = 5).isEmpty())
            assertEquals(0, delegate.messageReads)
        }

    @Test
    fun corpusSearchOrdersBySignalScoreAndSkipsRepairWrites() =
        runTest {
            val delegate = StoringProfileCorpusDao()
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val dao =
                EncryptingProfileCorpusDao(
                    delegate,
                    healer(unlocked = true),
                    SensitiveRoomRepairSink { batch -> repairs += batch },
                )
            dao.insertConversation(
                conversation(title = "low cats", seed = "seed").copy(id = "low", signalScore = 1f, selectedForAnalysis = true),
            )
            dao.insertConversation(
                conversation(title = "high cats", seed = "seed").copy(id = "high", signalScore = 9f, selectedForAnalysis = true),
            )
            dao.insertMessages(
                listOf(
                    message(content = "plain cats").copy(id = "m-low", conversationId = "low"),
                    message(content = "plain cats").copy(id = "m-high", conversationId = "high"),
                ),
            )
            delegate.conversations.replaceAll { row ->
                if (row.id == "low") row.copy(title = "low cats") else row
            }

            val matches = dao.searchSelectedConversations("run-1", "%cats%", limit = 1)

            assertEquals(listOf("high"), matches.map { it.id })
            assertEquals(0, delegate.messageReads)
            assertTrue(repairs.isEmpty())
        }

    @Test
    fun corpusReadOfPlaintextWhileUnlockedForwardsRepair() =
        runTest {
            val delegate = StoringProfileCorpusDao()
            delegate.conversations += conversation(title = "plaintext title", seed = "plaintext seed")
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val dao =
                EncryptingProfileCorpusDao(
                    delegate,
                    healer(unlocked = true),
                    SensitiveRoomRepairSink { batch -> repairs += batch },
                )

            val loaded = dao.getConversationsForRun("run-1").single()

            assertEquals("plaintext title", loaded.title)
            assertTrue(repairs.any { it.ref.field == "title" && it.encryptedValue.startsWith("PCENC:v1:aes-gcm:") })
            assertEquals("plaintext title", delegate.conversations.single().title)
        }

    @Test
    fun corpusReadOfPlaintextWhileLockedThrows() =
        runTest {
            val delegate = StoringProfileCorpusDao()
            delegate.conversations += conversation(title = "plaintext title", seed = "plaintext seed")
            val dao = EncryptingProfileCorpusDao(delegate, healer(unlocked = false), NoopRepairSink)

            val thrown =
                try {
                    dao.getConversationsForRun("run-1")
                    null
                } catch (error: Throwable) {
                    error
                }

            assertTrue(thrown is SensitivePersistenceLockedException)
            assertFalse(thrown?.message.orEmpty().contains("plaintext title"))
        }

    @Test
    fun findingsInsertStoresCiphertextAndKeepsCategoryPlaintext() =
        runTest {
            val delegate = StoringProfileFindingsDao()
            val dao = EncryptingProfileFindingsDao(delegate, healer(unlocked = true), NoopRepairSink)
            dao.insert(
                ProfileFindingsEntity(
                    id = "finding-1",
                    corpusRunId = "run-1",
                    category = "PATTERN",
                    content = "secret finding",
                ),
            )

            val stored = delegate.rows.single()
            assertEquals("PATTERN", stored.category)
            assertFalse(stored.content.contains("secret finding"))
            assertEquals("secret finding", dao.getByCategory("run-1", "PATTERN").single().content)
        }

    private fun healer(unlocked: Boolean): SensitivePersistenceSelfHealer =
        SensitivePersistenceSelfHealer(
            PrefixLocalDataEncryptionService(unlocked = unlocked),
            loggingPort,
        )

    private fun conversation(
        title: String,
        seed: String,
    ) = ProfileCorpusConversationEntity(
        id = "conv-1",
        corpusRunId = "run-1",
        externalId = "ext-1",
        title = title,
        provider = "CHATGPT",
        createdAtMs = 1L,
        userTokenCount = 1,
        assistantTokenCount = 1,
        messageCount = 1,
        userMessageCount = 1,
        embeddingSeedText = seed,
    )

    private fun message(content: String) =
        ProfileCorpusMessageEntity(
            id = "m-1",
            conversationId = "conv-1",
            corpusRunId = "run-1",
            role = "USER",
            content = content,
            createdAtMs = 1L,
            orderIndex = 0,
        )
}

private object NoopRepairSink : SensitiveRoomRepairSink {
    override suspend fun apply(repairs: List<SensitiveRoomReadRepair>) = Unit
}

private class StoringProfileCorpusDao : ProfileCorpusDao {
    val conversations = mutableListOf<ProfileCorpusConversationEntity>()
    val messages = mutableListOf<ProfileCorpusMessageEntity>()
    var messageReads: Int = 0

    override suspend fun insertConversation(entity: ProfileCorpusConversationEntity) {
        conversations.removeAll { it.id == entity.id }
        conversations += entity
    }

    override suspend fun insertConversations(entities: List<ProfileCorpusConversationEntity>) {
        entities.forEach { insertConversation(it) }
    }

    override suspend fun insertMessages(entities: List<ProfileCorpusMessageEntity>) {
        entities.forEach { entity ->
            messages.removeAll { it.id == entity.id }
            messages += entity
        }
    }

    override suspend fun getConversationsForRun(runId: String): List<ProfileCorpusConversationEntity> =
        conversations.filter { it.corpusRunId == runId }

    override suspend fun getConversationById(id: String): ProfileCorpusConversationEntity? = conversations.firstOrNull { it.id == id }

    override suspend fun getMessageById(id: String): ProfileCorpusMessageEntity? = messages.firstOrNull { it.id == id }

    override suspend fun getSelectedConversations(runId: String): List<ProfileCorpusConversationEntity> =
        conversations.filter { it.corpusRunId == runId && it.selectedForAnalysis }

    override suspend fun getMessagesForConversation(conversationId: String): List<ProfileCorpusMessageEntity> {
        messageReads += 1
        return messages.filter { it.conversationId == conversationId }.sortedBy { it.orderIndex }
    }

    override suspend fun getUserMessagesForRun(runId: String): List<ProfileCorpusMessageEntity> =
        messages.filter { it.corpusRunId == runId && it.role == "USER" }.sortedBy { it.orderIndex }

    override suspend fun getConversationCount(runId: String): Int = getConversationsForRun(runId).size

    override suspend fun getTotalSelectedUserTokens(runId: String): Int? = null

    override suspend fun updateConversation(entity: ProfileCorpusConversationEntity) {
        insertConversation(entity)
    }

    override suspend fun updateSignalScore(
        id: String,
        score: Float,
    ) = Unit

    override suspend fun updateClusterId(
        id: String,
        clusterId: Int,
    ) = Unit

    override suspend fun updateSelected(
        id: String,
        selected: Boolean,
    ) = Unit

    override suspend fun deleteConversationsForRun(runId: String) {
        conversations.removeAll { it.corpusRunId == runId }
    }

    override suspend fun deleteMessagesForRun(runId: String) {
        messages.removeAll { it.corpusRunId == runId }
    }

    override suspend fun searchSelectedConversations(
        runId: String,
        query: String,
        limit: Int,
    ): List<ProfileCorpusConversationEntity> = emptyList()

    override suspend fun getMessagesPage(
        conversationId: String,
        pageSize: Int,
        offset: Int,
    ): List<ProfileCorpusMessageEntity> = getMessagesForConversation(conversationId).drop(offset).take(pageSize)
}

private class StoringProfileFindingsDao : ProfileFindingsDao {
    val rows = mutableListOf<ProfileFindingsEntity>()

    override suspend fun insert(entity: ProfileFindingsEntity): Long {
        rows.removeAll { it.id == entity.id }
        rows += entity
        return 1L
    }

    override suspend fun getById(id: String): ProfileFindingsEntity? = rows.firstOrNull { it.id == id }

    override suspend fun getAll(runId: String): List<ProfileFindingsEntity> = rows.filter { it.corpusRunId == runId }

    override suspend fun getByCategory(
        runId: String,
        category: String,
    ): List<ProfileFindingsEntity> = rows.filter { it.corpusRunId == runId && it.category == category }

    override suspend fun deleteAll(runId: String) {
        rows.removeAll { it.corpusRunId == runId }
    }
}
