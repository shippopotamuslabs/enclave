package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort
import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeToolArgumentsCodecPort
import com.browntowndev.enclave.core.testing.FakeToolExecutor
import com.browntowndev.enclave.core.testing.FakeToolSearchResolverPort
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.download.ExternalFilesDir
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase
import com.browntowndev.enclave.application.util.FakeToolEnvelopeParserPort
import com.browntowndev.enclave.application.util.FakeToolStreamGatePort
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension
import java.io.File
import java.security.MessageDigest

@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34])
class ModelLoadIntegrityVerificationTest {
    @TempDir
    lateinit var tempDir: File

    @Test
    fun `llama service rejects tampered gguf before initializeEngine`() =
        runTest {
            val externalDir = File(tempDir, "ext").apply { mkdirs() }
            val modelsDir = File(externalDir, "models").apply { mkdirs() }
            val goodBytes = "authentic-gguf-payload".toByteArray()
            File(modelsDir, "model.gguf").writeBytes("tampered-gguf-payload!".toByteArray())

            val sessionManager = FakeLlamaChatSessionManager()
            val configId = LocalModelConfigurationId("cfg-1")
            val activeModelProvider =
                FakeActiveModelProvider().apply {
                    configurationsByType[ModelType.DEFAULT] = activeLocalConfig(configId, "Llama")
                }
            val localModelRepository =
                FakeLocalModelPort().apply {
                    registerLocalAsset(
                        repository = this,
                        configId = configId,
                        metadata =
                            LocalModelMetadata(
                                id = LocalModelId("m1"),
                                huggingFaceModelName = "test/repo",
                                remoteFileName = "model.gguf",
                                localFileName = "model.gguf",
                                sha256 = sha256Hex(goodBytes),
                                sizeInBytes = goodBytes.size.toLong(),
                                modelFileFormat = ModelFileFormat.GGUF,
                            ),
                    )
                }
            val service =
                LlamaInferenceServiceImpl(
                    sessionManager = sessionManager,
                    processThinkingTokens = ProcessThinkingTokensUseCase(),
                    loggingPort = FakeLoggingPort(),
                    localModelRepository = localModelRepository,
                    activeModelProvider = activeModelProvider,
                    files = AndroidLlamaInferenceFiles(contextWithExternalDir(externalDir), com.browntowndev.enclave.core.testing.FakeCryptoManagerPort(), FakeLoggingPort()),
                    modelType = ModelType.DEFAULT,
                    toolEnvelopeParserPort = FakeToolEnvelopeParserPort(),
                    toolStreamGatePort = FakeToolStreamGatePort(),
                    modelIntegrityVerifier =
                        com.browntowndev.enclave.core.testing.FakeModelFileIntegrityVerifier().apply {
                            failure = SecurityException("Model file SHA-256 mismatch")
                        },
                )

            val events = service.sendPrompt("hello").toList()
            val errorEvent = events.filterIsInstance<InferenceEvent.Error>().single()
            assertEquals(SecurityException::class.java, errorEvent.cause::class.java)
            assertTrue(sessionManager.engineFake.initializeCalls.isEmpty())
        }

    @Test
    fun `llama service rejects tampered mmproj companion before initializeEngine`() =
        runTest {
            val externalDir = File(tempDir, "ext-mmproj").apply { mkdirs() }
            val modelsDir = File(externalDir, "models").apply { mkdirs() }
            val goodGguf = "authentic-gguf-payload".toByteArray()
            val goodMmproj = "authentic-mmproj-bytes".toByteArray()
            File(modelsDir, "model.gguf").writeBytes(goodGguf)
            File(modelsDir, "mmproj.gguf").writeBytes("tampered-mmproj-bytes!".toByteArray())

            val sessionManager = FakeLlamaChatSessionManager()
            val configId = LocalModelConfigurationId("cfg-vision")
            val activeModelProvider =
                FakeActiveModelProvider().apply {
                    configurationsByType[ModelType.VISION] = activeLocalConfig(configId, "Llama Vision")
                }
            val localModelRepository =
                FakeLocalModelPort().apply {
                    registerLocalAsset(
                        repository = this,
                        configId = configId,
                        metadata =
                            LocalModelMetadata(
                                id = LocalModelId("m-vis"),
                                huggingFaceModelName = "test/repo",
                                remoteFileName = "model.gguf",
                                localFileName = "model.gguf",
                                sha256 = sha256Hex(goodGguf),
                                sizeInBytes = goodGguf.size.toLong(),
                                modelFileFormat = ModelFileFormat.GGUF,
                                isMultimodal = true,
                                mmprojRemoteFileName = "mmproj.gguf",
                                mmprojLocalFileName = "mmproj.gguf",
                                mmprojSha256 = sha256Hex(goodMmproj),
                                mmprojSizeInBytes = goodMmproj.size.toLong(),
                            ),
                    )
                }
            val service =
                LlamaInferenceServiceImpl(
                    sessionManager = sessionManager,
                    processThinkingTokens = ProcessThinkingTokensUseCase(),
                    loggingPort = FakeLoggingPort(),
                    localModelRepository = localModelRepository,
                    activeModelProvider = activeModelProvider,
                    files = AndroidLlamaInferenceFiles(contextWithExternalDir(externalDir), com.browntowndev.enclave.core.testing.FakeCryptoManagerPort(), FakeLoggingPort()),
                    modelType = ModelType.VISION,
                    toolEnvelopeParserPort = FakeToolEnvelopeParserPort(),
                    toolStreamGatePort = FakeToolStreamGatePort(),
                    modelIntegrityVerifier =
                        com.browntowndev.enclave.core.testing.FakeModelFileIntegrityVerifier().apply {
                            failure = SecurityException("Model file SHA-256 mismatch")
                        },
                )

            val events = service.sendPrompt("describe image").toList()
            val errorEvent = events.filterIsInstance<InferenceEvent.Error>().single()
            assertEquals(SecurityException::class.java, errorEvent.cause::class.java)
            assertTrue(sessionManager.engineFake.initializeCalls.isEmpty())
        }

    @Test
    fun `conversation manager rejects tampered litert model before opening engine`() {
        val externalDir = File(tempDir, "ext-litert").apply { mkdirs() }
        val modelsDir = File(externalDir, "models").apply { mkdirs() }
        val goodBytes = "authentic-litert-bytes".toByteArray()
        File(modelsDir, "model.litertlm").writeBytes("corrupted-litert-bytes".toByteArray())

        val configId = LocalModelConfigurationId("cfg-litert")
        val modelId = LocalModelId("m-litert")
        val activeModelProvider =
            FakeActiveModelProvider().apply {
                configurationsByType[ModelType.DEFAULT] = activeLocalConfig(configId, "LiteRT")
            }
        val localModelRepository =
            FakeLocalModelPort().apply {
                registerLocalAsset(
                    repository = this,
                    configId = configId,
                    metadata =
                        LocalModelMetadata(
                            id = modelId,
                            huggingFaceModelName = "test/litert",
                            remoteFileName = "model.litertlm",
                            localFileName = "model.litertlm",
                            sha256 = sha256Hex(goodBytes),
                            sizeInBytes = goodBytes.size.toLong(),
                            modelFileFormat = ModelFileFormat.LITERTLM,
                        ),
                )
            }
        val context = contextWithExternalDir(externalDir)
        val manager =
            ConversationManagerImpl(
                monotonicToolActivation = InMemoryMonotonicToolActivationStore(),
                toolArgumentsCodecPort = FakeToolArgumentsCodecPort(),
                externalFilesDirectory = ExternalFilesDirectoryPort { context.getExternalFilesDir(null)?.absolutePath?.let { ExternalFilesDir(it) } },
                imageToPngBytes = { error("No image expected") },
                localModelRepository = localModelRepository,
                activeModelProvider = activeModelProvider,
                loggingPort = FakeLoggingPort(),
                toolExecutor = FakeToolExecutor(),
                embeddingEnginePort = FakeEmbeddingEngine(),
                toolSearchResolverPort = FakeToolSearchResolverPort(),
                modelIntegrityVerifier =
                        com.browntowndev.enclave.core.testing.FakeModelFileIntegrityVerifier().apply {
                            failure = SecurityException("Model file SHA-256 mismatch")
                        },
            )

        assertThrows(SecurityException::class.java) {
            runTest {
                manager.getConversation(ModelType.DEFAULT)
            }
        }
    }

    private fun activeLocalConfig(
        configId: LocalModelConfigurationId,
        name: String,
    ) = ActiveModelConfiguration(
        id = configId,
        isLocal = true,
        name = name,
        modelId = "m1",
        systemPrompt = null,
        temperature = 0.7,
        topK = 40,
        topP = 0.9,
        maxTokens = 512,
        minP = 0.0,
        repetitionPenalty = 1.1,
        contextWindow = 4096,
        thinkingEnabled = false,
    )

    private fun registerLocalAsset(
        repository: FakeLocalModelPort,
        configId: LocalModelConfigurationId,
        metadata: LocalModelMetadata,
    ) = runBlocking {
        repository.upsertLocalAsset(LocalModelAsset(metadata = metadata, configurations = emptyList()))
        repository.upsertLocalConfiguration(
            LocalModelConfiguration(
                id = configId,
                localModelId = metadata.id,
                displayName = metadata.localFileName,
                maxTokens = 512,
                contextWindow = 4096,
                temperature = 0.7,
                topP = 0.9,
                topK = 40,
                repetitionPenalty = 1.1,
                systemPrompt = "",
            ),
        )
    }

    private fun contextWithExternalDir(externalDir: File): Context {
        val base = ApplicationProvider.getApplicationContext<Context>()
        return object : ContextWrapper(base) {
            override fun getExternalFilesDir(type: String?): File = externalDir
        }
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
