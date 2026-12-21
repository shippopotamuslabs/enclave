package com.browntowndev.enclave.core.infrastructure.data.profile

import com.browntowndev.enclave.core.infrastructure.data.FakeProfileAnalysisRunDao
import com.browntowndev.enclave.core.infrastructure.data.FakeProfileCorpusDao
import com.browntowndev.enclave.core.infrastructure.data.FakeProfileFindingsDao
import com.browntowndev.enclave.core.infrastructure.data.profile.parse.AnthropicExportParser
import com.browntowndev.enclave.core.infrastructure.data.profile.parse.GenericFallbackParser
import com.browntowndev.enclave.core.infrastructure.data.profile.parse.GoogleExportParser
import com.browntowndev.enclave.core.infrastructure.data.profile.parse.OpenAiExportParser
import com.browntowndev.enclave.core.infrastructure.data.profile.parse.XaiExportParser
import com.browntowndev.enclave.application.port.profile.ProfileExportStoragePort
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.InputStream

@Tag("slow")
class ProfileExportIngestionServiceCleanupTest {
    private val corpusDao = FakeProfileCorpusDao()
    private val findingsDao = FakeProfileFindingsDao()
    private val runDao = FakeProfileAnalysisRunDao()

    @TempDir
    lateinit var cacheDir: File

    private lateinit var service: ProfileExportIngestionService

    @BeforeEach
    fun setup() {
        val storage =
            object : ProfileExportStoragePort {
                override fun cacheDir(): String = cacheDir.absolutePath

                override fun openInputStream(uri: String): InputStream? = null
            }
        service =
            ProfileExportIngestionService(
                storage = storage,
                dao = corpusDao,
                findingsDao = findingsDao,
                runDao = runDao,
                openAiParser = OpenAiExportParser(),
                anthropicParser = AnthropicExportParser(),
                googleParser = GoogleExportParser(),
                xaiParser = XaiExportParser(),
                fallbackParser = GenericFallbackParser(),
            )
    }

    @Test
    fun `PP-130 clearCorpus deletes messages and conversations`() =
        runTest {
            service.clearCorpus("run-1")

            assertEquals(listOf("run-1"), corpusDao.deleteMessagesForRunCalls)
            assertEquals(listOf("run-1"), corpusDao.deleteConversationsForRunCalls)
        }

    @Test
    fun `PP-131 clearAll deletes corpus plus findings and run state`() =
        runTest {
            service.clearAll("run-2")

            assertEquals(listOf("run-2"), corpusDao.deleteMessagesForRunCalls)
            assertEquals(listOf("run-2"), corpusDao.deleteConversationsForRunCalls)
            assertEquals(listOf("run-2"), findingsDao.deleteAllCalls)
            assertEquals(listOf("run-2"), runDao.deleteCalls)
        }

    @Test
    fun `PP-132 clearAll deletes findings independently of clearCorpus`() =
        runTest {
            // clearCorpus should NOT delete findings
            service.clearCorpus("run-3")
            assertTrue(findingsDao.deleteAllCalls.isEmpty())

            // clearAll SHOULD delete findings
            service.clearAll("run-3")
            assertEquals(listOf("run-3"), findingsDao.deleteAllCalls)
        }
}
