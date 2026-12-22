package com.browntowndev.enclave.app

import android.content.Context
import android.os.Debug
import com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort
import com.browntowndev.enclave.application.media.EncryptedMediaFileCipher
import com.browntowndev.enclave.application.port.download.ModelFileIntegrityVerifierPort
import com.browntowndev.enclave.application.port.inference.ChatTitleGeneratorPort
import com.browntowndev.enclave.application.port.inference.CompactionSummarizerPort
import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.inference.InferenceFactoryPort
import com.browntowndev.enclave.application.port.inference.MonotonicToolActivationPort
import com.browntowndev.enclave.application.port.inference.OnDeviceInferenceCancellationPort
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.ToolArgumentsCodecPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.inference.ToolSearchEmbeddingCachePort
import com.browntowndev.enclave.application.port.inference.ToolSearchResolverPort
import com.browntowndev.enclave.application.port.profile.ProfileAnalysisInferencePort
import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.update.InstalledAppVersionPort
import com.browntowndev.enclave.core.infrastructure.inference.AndroidLlamaInferenceFiles
import com.browntowndev.enclave.core.infrastructure.inference.ConversationManagerImpl
import com.browntowndev.enclave.core.infrastructure.inference.ImageDownscaler
import com.browntowndev.enclave.core.infrastructure.inference.InferenceFactoryImpl
import com.browntowndev.enclave.core.infrastructure.inference.LlamaInferenceFiles
import com.browntowndev.enclave.core.infrastructure.inference.OnDeviceInferenceCancellationImpl
import com.browntowndev.enclave.core.infrastructure.inference.ProfileAnalysisInferenceAdapter
import com.browntowndev.enclave.core.infrastructure.inference.compaction.OnnxCompactionSummarizer
import com.browntowndev.enclave.core.infrastructure.inference.titlegen.OnnxChatTitleGenerator
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.AndroidUtilityModelAssets
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.IsolatedProcessUtilityOnnxBackend
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.UtilityModelAssets
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.UtilityOnnxExecutionBackend
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.media.MediaFileReadResult
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt module for inference engine components.
 * Inference services and ConversationManagers resolve models lazily from [LocalModelPort]
 * at runtime, eliminating the need for a startup cache.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class EngineModule {
    @Binds
    @Singleton
    abstract fun bindInferenceFactory(impl: InferenceFactoryImpl): InferenceFactoryPort

    @Binds
    abstract fun bindLlamaInferenceFiles(impl: AndroidLlamaInferenceFiles): LlamaInferenceFiles

    @Binds
    abstract fun bindUtilityModelAssets(impl: AndroidUtilityModelAssets): UtilityModelAssets

    @Binds
    @Singleton
    abstract fun bindUtilityOnnxExecutionBackend(
        impl: IsolatedProcessUtilityOnnxBackend,
    ): UtilityOnnxExecutionBackend

    @Binds
    @Singleton
    abstract fun bindProfileAnalysisInference(impl: ProfileAnalysisInferenceAdapter): ProfileAnalysisInferencePort

    @Binds
    @Singleton
    abstract fun bindChatTitleGeneratorPort(impl: OnnxChatTitleGenerator): ChatTitleGeneratorPort

    @Binds
    @Singleton
    abstract fun bindCompactionSummarizerPort(impl: OnnxCompactionSummarizer): CompactionSummarizerPort

    @Binds
    @Singleton
    abstract fun bindOnDeviceInferenceCancellationPort(
        impl: OnDeviceInferenceCancellationImpl,
    ): OnDeviceInferenceCancellationPort

    @Binds
    @Singleton
    abstract fun bindInstalledAppVersionPort(impl: InstalledAppVersionProvider): InstalledAppVersionPort

    companion object {
        // ENC-943 (LongParameterList, 14 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
        // Consolidated ConversationManagerPort provider - resolve models lazily via ModelRegistry
        // Each InferenceService gets its own manager instance to isolate Engine lifecycle per model file
        @Provides
        fun provideConversationManager(
            @ApplicationContext context: Context,
            localModelRepository: LocalModelPort,
            activeModelProvider: ActiveModelProviderPort,
            loggingPort: LoggingPort,
            toolExecutor: ToolExecutorPort,
            embeddingEnginePort: EmbeddingEnginePort,
            monotonicToolActivation: MonotonicToolActivationPort,
            toolSearchEmbeddingCache: ToolSearchEmbeddingCachePort,
            toolSearchResolverPort: ToolSearchResolverPort,
            modelIntegrityVerifier: ModelFileIntegrityVerifierPort,
            externalFilesDirectory: ExternalFilesDirectoryPort,
            outboundToolConfirmationPort: OutboundToolConfirmationPort,
            cryptoManager: CryptoManagerPort,
            toolArgumentsCodecPort: ToolArgumentsCodecPort,
        ): ConversationManagerPort =
            ConversationManagerImpl(
                externalFilesDirectory = externalFilesDirectory,
                localModelRepository = localModelRepository,
                activeModelProvider = activeModelProvider,
                loggingPort = loggingPort,
                toolExecutor = toolExecutor,
                embeddingEnginePort = embeddingEnginePort,
                toolArgumentsCodecPort = toolArgumentsCodecPort,
                monotonicToolActivation = monotonicToolActivation,
                toolSearchEmbeddingCache = toolSearchEmbeddingCache,
                toolSearchResolverPort = toolSearchResolverPort,
                outboundToolConfirmationPort = outboundToolConfirmationPort,
                modelIntegrityVerifier = modelIntegrityVerifier,
                imageToPngBytes = { uri ->
                    // ENC-356 slice C: decrypt encrypted-at-rest chat images in
                    // memory for the on-device LiteRT path; locked/corrupt fails closed.
                    val mediaCipher = EncryptedMediaFileCipher(cryptoManager)
                    ImageDownscaler.downscaleToPngBytes(context, uri, loggingPort = loggingPort) { stored ->
                        (mediaCipher.decryptStored(stored) as? MediaFileReadResult.Ok)?.bytes
                    }
                },
                nativeHeapAllocatedBytes = Debug::getNativeHeapAllocatedSize,
            )
    }
}
