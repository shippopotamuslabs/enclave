package com.browntowndev.enclave.app

import android.content.Context
import android.os.Debug
import com.browntowndev.enclave.domain.model.media.EncryptedMediaFileCipher
import com.browntowndev.enclave.domain.model.media.MediaFileReadResult
import com.browntowndev.enclave.domain.port.config.DistributionConfigurationPort
import com.browntowndev.enclave.domain.port.download.ModelFileIntegrityVerifierPort
import com.browntowndev.enclave.domain.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.domain.port.update.InstalledAppVersionPort
import com.browntowndev.enclave.domain.port.inference.ChatTitleGeneratorPort
import com.browntowndev.enclave.domain.port.inference.CompactionSummarizerPort
import com.browntowndev.enclave.domain.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.domain.port.inference.InferenceFactoryPort
import com.browntowndev.enclave.domain.port.inference.LoggingPort
import com.browntowndev.enclave.domain.port.inference.OnDeviceInferenceCancellationPort
import com.browntowndev.enclave.domain.port.inference.PromptModerationPort
import com.browntowndev.enclave.domain.port.inference.MonotonicToolActivationPort
import com.browntowndev.enclave.domain.port.inference.ToolSearchEmbeddingCachePort
import com.browntowndev.enclave.domain.port.inference.ToolExecutorPort
import com.browntowndev.enclave.domain.port.profile.ProfileAnalysisInferencePort
import com.browntowndev.enclave.domain.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.domain.port.repository.LocalModelRepositoryPort
import com.browntowndev.enclave.domain.port.security.CryptoManagerPort
import com.browntowndev.enclave.feature.inference.AndroidLlamaInferenceFiles
import com.browntowndev.enclave.feature.inference.ConversationManager
import com.browntowndev.enclave.feature.inference.ConversationManagerImpl
import com.browntowndev.enclave.feature.inference.ImageDownscaler
import com.browntowndev.enclave.feature.inference.InferenceFactoryImpl
import com.browntowndev.enclave.feature.inference.LlamaInferenceFiles
import com.browntowndev.enclave.feature.inference.OnDeviceInferenceCancellationImpl
import com.browntowndev.enclave.feature.inference.ProfileAnalysisInferenceAdapter
import com.browntowndev.enclave.feature.inference.moderation.NoOpPromptModerationPort
import com.browntowndev.enclave.feature.inference.moderation.ResponseModerationClassifier
import com.browntowndev.enclave.feature.inference.compaction.OnnxCompactionSummarizer
import com.browntowndev.enclave.feature.inference.titlegen.OnnxChatTitleGenerator
import com.browntowndev.enclave.feature.inference.utilityonnx.AndroidUtilityModelAssets
import com.browntowndev.enclave.feature.inference.utilityonnx.UtilityModelAssets
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Hilt module for inference engine components.
 * Inference services and ConversationManagers resolve models lazily from [LocalModelRepositoryPort]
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
    abstract fun bindDistributionConfiguration(impl: DistributionConfigurationImpl): DistributionConfigurationPort

    @Binds
    @Singleton
    abstract fun bindInstalledAppVersionPort(impl: InstalledAppVersionProvider): InstalledAppVersionPort

    companion object {
        // Consolidated ConversationManager provider - resolve models lazily via ModelRegistry
        // Each InferenceService gets its own manager instance to isolate Engine lifecycle per model file
        @Provides
        @Singleton
        fun providePromptModerationPort(
            distributionConfig: DistributionConfigurationPort,
            classifier: Provider<ResponseModerationClassifier>,
        ): PromptModerationPort =
            if (distributionConfig.isPlayStoreFlavor) {
                classifier.get()
            } else {
                NoOpPromptModerationPort
            }

        @Provides
        fun provideConversationManager(
            @ApplicationContext context: Context,
            localModelRepository: LocalModelRepositoryPort,
            activeModelProvider: ActiveModelProviderPort,
            loggingPort: LoggingPort,
            toolExecutor: ToolExecutorPort,
            embeddingEnginePort: EmbeddingEnginePort,
            monotonicToolActivation: MonotonicToolActivationPort,
            toolSearchEmbeddingCache: ToolSearchEmbeddingCachePort,
            modelIntegrityVerifier: ModelFileIntegrityVerifierPort,
            outboundToolConfirmationPort: OutboundToolConfirmationPort,
            cryptoManager: CryptoManagerPort,
        ): ConversationManager =
            ConversationManagerImpl(
                externalFilesDir = { context.getExternalFilesDir(null) },
                localModelRepository = localModelRepository,
                activeModelProvider = activeModelProvider,
                loggingPort = loggingPort,
                toolExecutor = toolExecutor,
                embeddingEnginePort = embeddingEnginePort,
                monotonicToolActivation = monotonicToolActivation,
                toolSearchEmbeddingCache = toolSearchEmbeddingCache,
                outboundToolConfirmationPort = outboundToolConfirmationPort,
                modelIntegrityVerifier = modelIntegrityVerifier,
                imageToPngBytes = { uri ->
                    // ENC-356 slice C: decrypt encrypted-at-rest chat images in
                    // memory for the on-device LiteRT path; locked/corrupt fails closed.
                    val mediaCipher = EncryptedMediaFileCipher(cryptoManager)
                    ImageDownscaler.downscaleToPngBytes(context, uri) { stored ->
                        (mediaCipher.decryptStored(stored) as? MediaFileReadResult.Ok)?.bytes
                    }
                },
                nativeHeapAllocatedBytes = Debug::getNativeHeapAllocatedSize,
            )
    }
}
