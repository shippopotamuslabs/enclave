package com.browntowndev.enclave.app

import com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort
import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.core.infrastructure.inference.ConversationManagerImpl
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeMonotonicToolActivationPort
import com.browntowndev.enclave.core.testing.FakeToolArgumentsCodecPort
import com.browntowndev.enclave.core.testing.FakeToolExecutor
import com.browntowndev.enclave.core.testing.FakeToolSearchResolverPort
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/**
 * Tests for EngineModule model provider behavior.
 * These tests verify fixes for Bug #5 (model registration crash on missing models).
 */
class EngineModuleTest {
    /**
     * Verify that ConversationManagerPort throws when no active configuration is registered.
     * This replaces the old "model registry returns null" test with the new
     * ActiveModelProviderPort / LocalModelPort logic.
     */
    @Test
    fun `conversation manager throws when no active configuration exists`() =
        runTest {
            // FakeActiveModelProvider has no configuration, so lookups return null.
            val manager =
                ConversationManagerImpl(
                    modelIntegrityVerifier = com.browntowndev.enclave.core.testing.FakeModelFileIntegrityVerifier(),
                    monotonicToolActivation = FakeMonotonicToolActivationPort(),
                    externalFilesDirectory = ExternalFilesDirectoryPort { null },
                    localModelRepository = FakeLocalModelPort(),
                    activeModelProvider = FakeActiveModelProvider(),
                    loggingPort = FakeLoggingPort(),
                    toolExecutor = FakeToolExecutor(),
                    embeddingEnginePort = FakeEmbeddingEngine(),
                    toolArgumentsCodecPort = FakeToolArgumentsCodecPort(),
                    toolSearchResolverPort = FakeToolSearchResolverPort(),
                    imageToPngBytes = { error("No image expected") },
                )

            assertThrows<IllegalStateException> {
                manager.getConversation(ModelType.MAIN, null)
            }
        }

    /**
     * Verify that ModelType enum has all expected pipeline model types.
     */
    @Test
    fun `model type enum has all pipeline models`() {
        // Verify pipeline model types exist
        assertEquals("draft_one", ModelType.DRAFT_ONE.apiValue)
        assertEquals("draft_two", ModelType.DRAFT_TWO.apiValue)
        assertEquals("main", ModelType.MAIN.apiValue)
        assertEquals("default", ModelType.DEFAULT.apiValue)
        assertEquals("vision", ModelType.VISION.apiValue)
    }

    /**
     * Verify ModelType.fromApiValue returns correct types.
     */
    @Test
    fun `model type from api value works correctly`() {
        assertEquals(ModelType.DRAFT_ONE, ModelType.fromApiValue("draft_one"))
        assertEquals(ModelType.DRAFT_TWO, ModelType.fromApiValue("draft_two"))
        assertEquals(ModelType.MAIN, ModelType.fromApiValue("main"))
        assertEquals(ModelType.DEFAULT, ModelType.fromApiValue("default"))
    }

    /**
     * Verify ModelType defaults to MAIN for unknown values.
     */
    @Test
    fun `model type defaults to main for unknown values`() {
        assertEquals(ModelType.MAIN, ModelType.fromApiValue("unknown"))
        assertEquals(ModelType.MAIN, ModelType.fromApiValue(""))
        assertEquals(ModelType.MAIN, ModelType.fromApiValue("fast"))
        assertEquals(ModelType.MAIN, ModelType.fromApiValue("thinking"))
    }

    @Test
    fun `download okHttpClient disables automatic redirects`() {
        val downloadClient = NetworkModule.provideDownloadOkHttpClient()
        assertFalse(downloadClient.followRedirects)
        assertFalse(downloadClient.followSslRedirects)
    }
}
