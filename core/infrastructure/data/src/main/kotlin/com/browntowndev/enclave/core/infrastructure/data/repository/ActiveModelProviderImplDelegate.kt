package com.browntowndev.enclave.core.infrastructure.data.repository
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderDao
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.domain.model.chat.ChatModelOverride
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.error.ActiveModelConfigurationDecryptException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType

internal class ActiveModelDisplayFields(
    val displayName: String,
    val modelId: String,
    val systemPrompt: String?,
)

internal class ActiveModelProviderImplDelegate(
    private val localModelsDao: LocalModelsDao,
    private val localConfigsDao: LocalModelConfigurationsDao,
    private val mediaProviderDao: MediaProviderDao,
    private val ttsProviderDao: TtsProviderDao,
    private val localEncryption: LocalDataEncryptionService,
) {
    suspend fun loadLocalDefaultConfiguration(localConfigId: LocalModelConfigurationId): ActiveModelConfiguration? {
        val config = localConfigsDao.getById(localConfigId) ?: return null
        val model = localModelsDao.getById(config.localModelId) ?: return null
        return buildLocalConfiguration(
            id = config.id,
            display =
                ActiveModelDisplayFields(
                    displayName = model.displayName,
                    modelId = model.localFilename,
                    systemPrompt =
                        config.systemPrompt?.let {
                            decryptStringOrNull(
                                it,
                                AadContext("LocalModelConfigurationEntity", "systemPrompt", config.id.value).toBytes(),
                            )
                        },
                ),
            config = config,
            model = model,
        )
    }

    /**
     * Shared local-kind construction for the default and override paths.
     * Callers resolve [displayName]/[modelId]/[systemPrompt] (and the
     * default path's null guards) so per-path decrypt and fallback
     * semantics stay exactly as they were; every other field derives
     * from the nullable [config]/[model] the same way on both paths.
     */
    fun buildLocalConfiguration(
        id: LocalModelConfigurationId,
        display: ActiveModelDisplayFields,
        config: LocalModelConfigurationEntity?,
        model: LocalModelEntity?,
    ): ActiveModelConfiguration =
        ActiveModelConfiguration(
            id = id,
            isLocal = true,
            name = display.displayName,
            modelId = display.modelId,
            systemPrompt = display.systemPrompt,
            isMultimodal = model?.isMultimodal ?: false,
            reasoningEffort = null,
            temperature = config?.temperature,
            topK = config?.topK,
            topP = config?.topP,
            maxTokens = config?.maxTokens,
            minP = config?.minP,
            repetitionPenalty = config?.repetitionPenalty,
            contextWindow = config?.contextWindow,
            thinkingEnabled = config?.thinkingEnabled ?: false,
            reasoningBudget = config?.reasoningBudget,
            maxTokensDisabled = false,
            temperatureDisabled = false,
            topPDisabled = false,
            topKDisabled = false,
            minPDisabled = false,
            frequencyPenaltyDisabled = false,
            presencePenaltyDisabled = false,
            localModelFormat = model?.modelFileFormat,
            apiProvider = null,
        )

    suspend fun loadMediaDefaultConfiguration(mediaProviderId: MediaProviderId): ActiveModelConfiguration? {
        val provider = mediaProviderDao.getMediaProvider(mediaProviderId.value) ?: return null
        val decryptedName =
            decryptStringOrNull(
                provider.displayName,
                AadContext("MediaProviderEntity", "displayName", provider.id).toBytes(),
            ) ?: provider.displayName
        val decryptedModelName =
            provider.modelName?.let {
                decryptStringOrNull(
                    it,
                    AadContext("MediaProviderEntity", "modelName", provider.id).toBytes(),
                )
            } ?: ""
        return buildMediaTtsConfiguration(
            id = ApiModelConfigurationId(provider.id),
            displayName = decryptedName,
            modelId = decryptedModelName,
            apiProvider = provider.provider,
            baseUrl = provider.baseUrl,
        )
    }

    suspend fun loadTtsDefaultConfiguration(ttsProviderId: TtsProviderId): ActiveModelConfiguration? {
        val provider = ttsProviderDao.getTtsProvider(ttsProviderId.value) ?: return null
        val decryptedName =
            decryptStringOrNull(
                provider.displayName,
                AadContext("TtsProviderEntity", "displayName", provider.id).toBytes(),
            ) ?: provider.displayName
        val decryptedVoiceName =
            decryptStringOrNull(
                provider.voiceName,
                AadContext("TtsProviderEntity", "voiceName", provider.id).toBytes(),
            ) ?: provider.voiceName
        return buildMediaTtsConfiguration(
            id = ApiModelConfigurationId(provider.id),
            displayName = decryptedName,
            modelId = decryptedVoiceName,
            apiProvider = provider.provider,
            baseUrl = provider.baseUrl,
        )
    }

    /**
     * Shared construction for the media and TTS default paths, which
     * differ only in which decrypted secondary field becomes the model
     * id (media modelName, TTS voiceName — resolved, with each path's
     * own fallback, by the callers).
     */
    fun buildMediaTtsConfiguration(
        id: ApiModelConfigurationId,
        displayName: String,
        modelId: String,
        apiProvider: ApiProvider,
        baseUrl: String?,
    ): ActiveModelConfiguration =
        ActiveModelConfiguration(
            id = id,
            isLocal = false,
            name = displayName,
            modelId = modelId,
            systemPrompt = null,
            apiProvider = apiProvider,
            apiBaseUrl = baseUrl ?: apiProvider.defaultBaseUrl(),
            thinkingEnabled = false,
            temperature = null,
            topP = null,
            topK = null,
            maxTokens = null,
            minP = null,
            repetitionPenalty = null,
            contextWindow = null,
        )

    suspend fun loadLocalConfiguration(override: ChatModelOverride.Local): ActiveModelConfiguration? {
        val config = localConfigsDao.getById(override.configId)
        val model = config?.let { localModelsDao.getById(it.localModelId) }
        return buildLocalConfiguration(
            id = override.configId,
            display =
                ActiveModelDisplayFields(
                    displayName = model?.displayName?.takeIf { it.isNotBlank() } ?: override.displayName,
                    modelId = model?.localFilename ?: "",
                    systemPrompt =
                        config?.systemPrompt?.let {
                            decryptStringOrNull(
                                it,
                                AadContext("LocalModelConfigurationEntity", "systemPrompt", override.configId.value).toBytes(),
                            )
                        },
                ),
            config = config,
            model = model,
        )
    }

    fun decryptRequired(
        stored: String,
        aad: ByteArray,
        modelType: ModelType,
    ): String =
        decryptStringOrNull(stored, aad)
            ?: throw ActiveModelConfigurationDecryptException(modelType)

    fun decryptStringOrNull(
        stored: String,
        aad: ByteArray,
    ): String? = runCatching { localEncryption.decryptString(stored, aad) }.getOrNull()
}
