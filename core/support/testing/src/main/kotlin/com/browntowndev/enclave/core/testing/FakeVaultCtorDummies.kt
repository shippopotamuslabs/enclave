package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.artifactLocalFileNames
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.config.RemoteModelAsset
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import com.browntowndev.enclave.domain.model.download.ModelFileName
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.download.ModelFileScannerPort
import com.browntowndev.enclave.application.port.repository.CleanupPort
import com.browntowndev.enclave.application.port.repository.ModelConfigFetcherPort
import com.browntowndev.enclave.application.port.repository.TransactionProviderPort
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.UtilityModelId
import com.browntowndev.enclave.domain.model.config.UtilityModelMetadata
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.device.SnapdragonTier
import com.browntowndev.enclave.domain.model.media.LocalImageGenTriState
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities
import com.browntowndev.enclave.application.port.device.SnapdragonTierPort
import com.browntowndev.enclave.application.port.download.QnnPackInstallProgressListener
import com.browntowndev.enclave.application.port.download.QnnPackInstallerPort
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.config.OpenRouterModelEndpoint
import com.browntowndev.enclave.domain.model.media.GenerationSettings
import com.browntowndev.enclave.application.port.media.GpuCapabilityPort
import com.browntowndev.enclave.application.port.media.MusicGenerationPort
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogResult
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.application.port.media.LocalImageGenerationCapabilityPort
import com.browntowndev.enclave.application.port.repository.UtilityModelPort
import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import com.browntowndev.enclave.application.port.media.AudioCapturePort
import com.browntowndev.enclave.application.port.inference.WhisperInferencePort
import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf

/**
 * Minimal port fakes (ENC-28) used to construct real use-case objects in tests
 * whose behavior is exercised through other collaborators. Each returns inert
 * defaults; recording variants live in their own fakes where tests need them.
 */
class FakeModelConfigFetcher : ModelConfigFetcherPort {
    /** Result returned by [getPersistedParsedCatalog]; defaults to the historical failure. */
    var persistedCatalogResult: Result<ParsedModelCatalog> =
        Result.failure(UnsupportedOperationException("not used in tests"))

    /** Result returned by [fetchParsedCatalog]; defaults to the historical failure. */
    var parsedCatalogResult: Result<ParsedModelCatalog> =
        Result.failure(UnsupportedOperationException("not used in tests"))

    /** Result returned by [fetchRemoteConfig]; defaults to the historical empty success. */
    var fetchRemoteConfigResult: Result<List<LocalModelAsset>> = Result.success(emptyList())

    /** Value returned by [toLocalModelAssets]; defaults to the historical empty list. */
    var localModelAssetsResult: List<LocalModelAsset> = emptyList()

    override suspend fun fetchRemoteConfig(): Result<List<LocalModelAsset>> = fetchRemoteConfigResult

    override suspend fun fetchParsedCatalog(): Result<ParsedModelCatalog> = parsedCatalogResult

    override suspend fun getPersistedParsedCatalog(): Result<ParsedModelCatalog> = persistedCatalogResult

    override fun toLocalModelAssets(assets: List<RemoteModelAsset>): List<LocalModelAsset> = localModelAssetsResult
}

class FakeTransactionProvider : TransactionProviderPort {
    /** Number of [runInTransaction] invocations (ENC-28). */
    var runInTransactionCallCount = 0
        private set

    override suspend fun <T> runInTransaction(block: suspend () -> T): T {
        runInTransactionCallCount++
        return block()
    }
}

class FakeModelFileScanner : ModelFileScannerPort {
    /** Recorded delete calls for assertions (ENC-28). */
    val deletedModelIds = mutableListOf<LocalModelId>()
    val deletedFileNames = mutableListOf<ModelFileName>()

    /** When set for an id, [deleteModelFile] throws it without recording the delete (ENC-1313). */
    var deleteModelFileFailures: Map<LocalModelId, Throwable> = emptyMap()

    /** Optional file-name allowlist; when non-null, only unlisted expected files are reported missing. */
    var presentFileNames: Set<String>? = null

    /** Result returned by [scanAndCreateDirIfNotExist] when [presentFileNames] is null. */
    var scanResult: ModelScanResult =
        ModelScanResult(missingModels = emptyList(), partialDownloads = emptyMap(), allValid = true)

    /** Every (expectedModels, utilityAssets) pair passed to [scanAndCreateDirIfNotExist], in call order. */
    val scanCalls = mutableListOf<Pair<Map<ModelType, LocalModelAsset>, List<LocalModelAsset>>>()

    override suspend fun scanAndCreateDirIfNotExist(
        expectedModels: Map<ModelType, LocalModelAsset>,
        utilityAssets: List<LocalModelAsset>,
    ): ModelScanResult {
        scanCalls += expectedModels to utilityAssets
        val present = presentFileNames ?: return scanResult
        val allExpected = (expectedModels.values + utilityAssets).distinctBy { it.metadata.sha256 }
        val missing = allExpected.filter { it.metadata.localFileName !in present }
        return ModelScanResult(
            missingModels = missing,
            partialDownloads = emptyMap(),
            allValid = missing.isEmpty(),
            missingOrInvalidFileNames =
                missing.artifactLocalFileNames().filter { it !in present },
        )
    }

    override suspend fun deleteModelFile(localModelId: LocalModelId) {
        deleteModelFileFailures[localModelId]?.let { throw it }
        deletedModelIds += localModelId
    }

    override suspend fun deleteModelFileByLocalFileName(localFileName: ModelFileName) {
        deletedFileNames += localFileName
    }
}

class FakeApiKeyProvider : ApiKeyProviderPort {
    private val keys = mutableMapOf<String, String>()

    /** Aliases passed to [getApiKey], in call order (ENC-28). */
    val getApiKeyCalls = mutableListOf<String>()

    /** Aliases passed to [hasApiKey], in call order (ENC-1172). */
    val hasApiKeyCalls = mutableListOf<String>()

    /** Aliases passed to [deleteApiKey], in call order (ENC-1172). */
    val deleteApiKeyCalls = mutableListOf<String>()

    /** When set, [deleteApiKey] records the call then throws this failure (ENC-1172). */
    var deleteApiKeyFailure: Throwable? = null

    override suspend fun getApiKey(credentialAlias: String): String? {
        getApiKeyCalls += credentialAlias
        return keys[credentialAlias]
    }

    override suspend fun hasApiKey(credentialAlias: String): Boolean {
        hasApiKeyCalls += credentialAlias
        return !keys[credentialAlias].isNullOrBlank()
    }

    override fun saveApiKey(credentialAlias: String, apiKey: String) {
        keys[credentialAlias] = apiKey
    }

    override fun deleteApiKey(credentialAlias: String) {
        deleteApiKeyCalls += credentialAlias
        deleteApiKeyFailure?.let { throw it }
        keys.remove(credentialAlias)
    }
}

class FakeCleanupRepository : CleanupPort {
    var clearAllDataCallCount = 0
    var clearUserContentCallCount = 0

    /** When set, [clearUserContent] throws this after recording the call. */
    var clearUserContentFailure: Throwable? = null

    /** When set, [clearAllData] throws this after recording the call. */
    var clearAllDataFailure: Throwable? = null

    override suspend fun clearAllData() {
        clearAllDataCallCount++
        clearAllDataFailure?.let { throw it }
    }

    override suspend fun clearUserContent() {
        clearUserContentCallCount++
        clearUserContentFailure?.let { throw it }
    }

    /** Number of [deleteAllArtifacts] calls so far (ENC-28). */
    var deleteAllArtifactsCallCount = 0

    /** When set, [deleteAllArtifacts] throws this after recording the call (ENC-28). */
    var deleteAllArtifactsFailure: Throwable? = null

    override suspend fun deleteAllArtifacts() {
        deleteAllArtifactsCallCount++
        deleteAllArtifactsFailure?.let { throw it }
    }
}

class FakeGpuCapability : GpuCapabilityPort {
    /** Returned by [isLocalImageGenerationSupported]; defaults to the historical false. */
    var localImageGenerationSupported: Boolean = false

    override fun isLocalImageGenerationSupported(): Boolean = localImageGenerationSupported
}

class FakeLocalImageGenerationCapability : LocalImageGenerationCapabilityPort {
    /** Capabilities returned by [getCapabilities]; defaults to the historical all-NO set. */
    @get:JvmName("capabilitiesBacking")
    var capabilities: LocalImageGenerationCapabilities =
        LocalImageGenerationCapabilities(
            npuAvailable = LocalImageGenTriState.NO,
            sd15NpuSupported = LocalImageGenTriState.NO,
            sd15CpuSupported = LocalImageGenTriState.NO,
            sdxlNpuSupported = LocalImageGenTriState.NO,
            recommendedBackend = LocalImageGenerationBackendKind.NONE,
            recommendedModelId = null,
            diagnostics = emptyList(),
        )

    /** Number of [getCapabilities] calls so far (ENC-28). */
    var getCapabilitiesCallCount: Int = 0
        private set

    override fun getCapabilities(): LocalImageGenerationCapabilities {
        getCapabilitiesCallCount++
        return capabilities
    }
}

class FakeQnnPackInstaller : QnnPackInstallerPort {
    /** Value returned by [installIfNeeded]; defaults to the historical false. */
    var installResult: Boolean = false

    /** Every metadata passed to [installIfNeeded], in call order. */
    val installCalls = mutableListOf<LocalModelMetadata>()

    override suspend fun installIfNeeded(
        metadata: LocalModelMetadata,
        progressListener: QnnPackInstallProgressListener?,
    ): Boolean {
        installCalls += metadata
        return installResult
    }
}

class FakeSnapdragonTier : SnapdragonTierPort {
    override fun currentTier(): SnapdragonTier = SnapdragonTier.UNKNOWN
}

class FakeUtilityModelPort : UtilityModelPort {
    /** Per-type metadata returned by [getByUtilityType]; empty (null) by default (ENC-28). */
    val metadataByType = mutableMapOf<UtilityType, UtilityModelMetadata>()

    /** Ids passed to [softDelete], in call order (ENC-28). */
    val softDeletedIds = mutableListOf<UtilityModelId>()

    override suspend fun getByUtilityType(utilityType: UtilityType): UtilityModelMetadata? = metadataByType[utilityType]

    override suspend fun getAllActive(): List<UtilityModelMetadata> = metadataByType.values.toList()

    override fun observeAllActive(): Flow<List<UtilityModelMetadata>> = flowOf(emptyList())

    override suspend fun getById(id: UtilityModelId): UtilityModelMetadata? = null

    override suspend fun getBySha256(sha256: String): UtilityModelMetadata? = null

    override suspend fun upsert(metadata: UtilityModelMetadata): UtilityModelId = metadata.id

    override suspend fun softDelete(id: UtilityModelId) {
        softDeletedIds += id
    }
}

class FakeAudioCapture : AudioCapturePort {
    override fun audioChunks(): Flow<FloatArray> = emptyFlow()
}

class FakeWhisperInference : WhisperInferencePort {
    override suspend fun initialize(modelPath: DownloadedModelPath) = Unit

    override suspend fun transcribe(samples: FloatArray): String = ""

    override suspend fun close() = Unit
}

class FakeUtilityModelFile : UtilityModelFilePort {
    /** Path returned by [resolveLocalModelPath]; null (not downloaded) by default (ENC-28). */
    var localModelPath: DownloadedModelPath? = null

    /** Metadata passed to [resolveLocalModelPath], in call order (ENC-28). */
    val resolveLocalModelPathCalls = mutableListOf<LocalModelMetadata>()

    override suspend fun resolveUtilityModelPath(utilityType: UtilityType): DownloadedModelPath? = null

    override suspend fun resolveLocalModelPath(metadata: LocalModelMetadata): DownloadedModelPath? {
        resolveLocalModelPathCalls += metadata
        return localModelPath
    }
}

class FakeMusicGenerationPort : MusicGenerationPort {
    var result: Result<ByteArray> = Result.success(ByteArray(0))

    /** Prompts passed to [generateMusic], in call order (ENC-28). */
    val calls = mutableListOf<String>()

    /** Providers passed to [generateMusic], in call order (ENC-28). */
    val providerCalls = mutableListOf<MediaProviderAsset>()

    /** Settings passed to [generateMusic], in call order (ENC-28). */
    val settingsCalls = mutableListOf<GenerationSettings>()

    override suspend fun generateMusic(
        prompt: String,
        provider: MediaProviderAsset,
        settings: GenerationSettings,
    ): Result<ByteArray> {
        calls += prompt
        providerCalls += provider
        settingsCalls += settings
        return result
    }
}

class FakeApiModelCatalogPort : ApiModelCatalogPort {
    /** Recorded calls for assertions (ENC-28). */
    data class FetchModelsCall(
        val provider: ApiProvider,
        val credential: String,
        val baseUrl: String?,
    )

    data class FetchModelCall(
        val provider: ApiProvider,
        val credential: String,
        val modelId: String,
        val baseUrl: String?,
    )

    data class FetchFalCatalogPageCall(
        val credential: String,
        val category: String?,
        val query: String?,
        val status: String,
    )

    val fetchModelsCalls = mutableListOf<FetchModelsCall>()
    val fetchModelCalls = mutableListOf<FetchModelCall>()
    val fetchFalCatalogPageCalls = mutableListOf<FetchFalCatalogPageCall>()

    /** Result returned by [fetchModels]; defaults to the historical empty catalog. */
    var modelsResult: ApiModelCatalogResult = ApiModelCatalogResult(models = emptyList())

    /** Optional handler for [fetchFalCatalogPage]; when null, delegates to [fetchModels]. */
    var falPageHandler: (suspend (FetchFalCatalogPageCall) -> ApiModelCatalogResult)? = null

    /** Model returned by [fetchModel]; defaults to the historical null. */
    var modelResult: DiscoveredApiModel? = null

    /** When non-null, [fetchModels] throws this (ENC-1158 catalog-failure tests). */
    var fetchModelsFailure: Throwable? = null

    /** Optional failure thrown by [fetchModels] and [fetchModel] to simulate catalog outages. */
    var failure: Throwable? = null

    override suspend fun fetchModels(
        provider: ApiProvider,
        credential: String,
        baseUrl: String?,
    ): ApiModelCatalogResult {
        fetchModelsCalls += FetchModelsCall(provider, credential, baseUrl)
        fetchModelsFailure?.let { throw it }
        failure?.let { throw it }
        return modelsResult
    }

    override suspend fun fetchModel(
        provider: ApiProvider,
        credential: String,
        modelId: String,
        baseUrl: String?,
    ): DiscoveredApiModel? {
        fetchModelCalls += FetchModelCall(provider, credential, modelId, baseUrl)
        failure?.let { throw it }
        return modelResult
    }

    override suspend fun fetchFalCatalogPage(
        credential: String,
        category: String?,
        query: String?,
        status: String,
    ): ApiModelCatalogResult {
        val call =
            FetchFalCatalogPageCall(
                credential = credential,
                category = category,
                query = query,
                status = status,
            )
        fetchFalCatalogPageCalls += call
        falPageHandler?.let { return it(call) }
        return fetchModels(provider = ApiProvider.FAL, credential = credential)
    }
}
