package com.browntowndev.enclave.feature.download

import androidx.compose.runtime.Immutable
import com.browntowndev.enclave.domain.model.config.CatalogAssetRequirement
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.DownloadSource
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.domain.model.download.OptionalPackDownloadStatus
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType

/**
 * Every [DownloadViewModel] callback the download screens need, grouped
 * into one required contract (ENC-891, mirroring `DataControlsActions`):
 * constructed once in `ModelDownloadRoute` and passed through
 * `ModelDownloadScreen` into `DownloadScreenContent`, so a forgotten
 * wiring is a compile error instead of a silent no-op default.
 */
@Immutable
data class DownloadActions(
    val onReady: () -> Unit,
    val onSchedulePendingDownloadCheck: () -> Unit,
    val onPauseDownloads: () -> Unit,
    val onResumeDownloads: () -> Unit,
    val onCancelDownloads: () -> Unit,
    val onRetryFailed: () -> Unit,
    val onWifiOnlyChange: (Boolean) -> Unit,
    val onDownloadOnMobileData: () -> Unit,
    val onDownloadOptionalPack: (String) -> Unit,
    val onRetryOptionalPack: (String) -> Unit,
    val onSkipOptionalPack: (String) -> Unit,
    val onSetRememberSkipDecision: (Boolean) -> Unit,
    val onConfirmSkipOptionalPack: () -> Unit,
    val onDismissSkipOptionalPackSheet: () -> Unit,
)

/** Mirror of domain download status for presentation (ENC-651); mapped in the ViewModel. */
enum class DownloadStatusUi {
    IDLE, CHECKING, DOWNLOADING, FINALIZING, WIFI_BLOCKED, READY, PAUSED, ERROR,
}

/** Mirror of domain file status for presentation (ENC-651); mapped in the ViewModel. */
enum class FileStatusUi {
    QUEUED, DOWNLOADING, COMPLETE, FAILED, PAUSED,
}

/** Presentation status for an opt-in optional pack on [ModelDownloadScreen] (ENC-856). */
enum class OptionalPackStatusUi {
    IDLE, QUEUED, DOWNLOADING, FINALIZING, COMPLETE, FAILED, SKIPPED,
}

fun OptionalPackDownloadStatus.toUi(): OptionalPackStatusUi =
    when (this) {
        OptionalPackDownloadStatus.IDLE -> OptionalPackStatusUi.IDLE
        OptionalPackDownloadStatus.QUEUED -> OptionalPackStatusUi.QUEUED
        OptionalPackDownloadStatus.DOWNLOADING -> OptionalPackStatusUi.DOWNLOADING
        OptionalPackDownloadStatus.FINALIZING -> OptionalPackStatusUi.FINALIZING
        OptionalPackDownloadStatus.COMPLETE -> OptionalPackStatusUi.COMPLETE
        OptionalPackDownloadStatus.FAILED -> OptionalPackStatusUi.FAILED
        OptionalPackDownloadStatus.SKIPPED -> OptionalPackStatusUi.SKIPPED
    }

@Immutable
data class OptionalPackUiModel(
    val packId: String,
    val displayName: String,
    val totalBytes: Long,
    val bytesDownloaded: Long = 0L,
    val progress: Float = 0f,
    val speedMBs: Double? = null,
    val postProcessProgress: Float? = null,
    val status: OptionalPackStatusUi = OptionalPackStatusUi.IDLE,
    val errorMessage: String? = null,
)

@Immutable
data class SkipOptionalPackSheetUi(
    val packId: String,
    val displayName: String,
    val isDownloading: Boolean,
    val rememberDecision: Boolean = true,
)

fun DownloadStatus.toUi(): DownloadStatusUi =
    when (this) {
        DownloadStatus.IDLE -> DownloadStatusUi.IDLE
        DownloadStatus.CHECKING -> DownloadStatusUi.CHECKING
        DownloadStatus.DOWNLOADING -> DownloadStatusUi.DOWNLOADING
        DownloadStatus.FINALIZING -> DownloadStatusUi.FINALIZING
        DownloadStatus.WIFI_BLOCKED -> DownloadStatusUi.WIFI_BLOCKED
        DownloadStatus.READY -> DownloadStatusUi.READY
        DownloadStatus.PAUSED -> DownloadStatusUi.PAUSED
        DownloadStatus.ERROR -> DownloadStatusUi.ERROR
    }

fun FileStatus.toUi(): FileStatusUi =
    when (this) {
        FileStatus.QUEUED -> FileStatusUi.QUEUED
        FileStatus.DOWNLOADING -> FileStatusUi.DOWNLOADING
        FileStatus.COMPLETE -> FileStatusUi.COMPLETE
        FileStatus.FAILED -> FileStatusUi.FAILED
        FileStatus.PAUSED -> FileStatusUi.PAUSED
    }

fun DownloadStatusUi.toDomain(): DownloadStatus =
    when (this) {
        DownloadStatusUi.IDLE -> DownloadStatus.IDLE
        DownloadStatusUi.CHECKING -> DownloadStatus.CHECKING
        DownloadStatusUi.DOWNLOADING -> DownloadStatus.DOWNLOADING
        DownloadStatusUi.FINALIZING -> DownloadStatus.FINALIZING
        DownloadStatusUi.WIFI_BLOCKED -> DownloadStatus.WIFI_BLOCKED
        DownloadStatusUi.READY -> DownloadStatus.READY
        DownloadStatusUi.PAUSED -> DownloadStatus.PAUSED
        DownloadStatusUi.ERROR -> DownloadStatus.ERROR
    }

fun FileStatusUi.toDomain(): FileStatus =
    when (this) {
        FileStatusUi.QUEUED -> FileStatus.QUEUED
        FileStatusUi.DOWNLOADING -> FileStatus.DOWNLOADING
        FileStatusUi.COMPLETE -> FileStatus.COMPLETE
        FileStatusUi.FAILED -> FileStatus.FAILED
        FileStatusUi.PAUSED -> FileStatus.PAUSED
    }

/**
 * Presentation mirror of domain [DownloadModelsResult] for [ModelDownloadScreen].
 * Enum and value-class fields are carried as their raw names/values so
 * [toDomain] reconstructs the domain result losslessly for the ViewModel.
 */
@Immutable
data class DownloadModelsResultUi(
    val allModels: Map<String, DownloadLocalModelAssetUi>,
    val utilityAssets: List<DownloadLocalModelAssetUi> = emptyList(),
    val modelsToDownload: List<DownloadLocalModelAssetUi>,
    val scanResult: ModelScanResultUi,
    val optionalModelsToDownload: List<DownloadLocalModelAssetUi> = emptyList(),
    val availableToRedownload: List<DownloadLocalModelAssetUi> = emptyList(),
    val imageGenerationPackMemberSha256s: Set<String> = emptySet(),
    val imageEditPackMemberSha256s: Set<String> = emptySet(),
) {
    /**
     * Stable identity for the screen's `hiltViewModel` key: combines the demand and
     * carried-optional lists (ENC-910) so the ViewModel is recreated when either shape's
     * download offer changes.
     */
    fun viewModelKey(): String = listOf(modelsToDownload, optionalModelsToDownload).hashCode().toString()
}

@Immutable
data class ModelScanResultUi(
    val missingModels: List<DownloadLocalModelAssetUi>,
    val partialDownloads: Map<String, Long>,
    val allValid: Boolean,
    val directoryError: Boolean = false,
    val invalidModels: List<DownloadLocalModelAssetUi> = emptyList(),
    val localZipInstallModels: List<DownloadLocalModelAssetUi> = emptyList(),
)

@Immutable
data class DownloadLocalModelAssetUi(
    val metadata: DownloadLocalModelMetadataUi,
    val configurations: List<DownloadLocalModelConfigurationUi>,
)

@Immutable
data class DownloadLocalModelMetadataUi(
    val id: String,
    val displayName: String = "",
    val huggingFaceModelName: String,
    val huggingFacePath: String? = null,
    val remoteFileName: String,
    val localFileName: String,
    val sha256: String,
    val sizeInBytes: Long,
    val modelFileFormat: String,
    val source: String,
    val utilityType: String? = null,
    val isMultimodal: Boolean = false,
    val mmprojRemoteFileName: String? = null,
    val mmprojLocalFileName: String? = null,
    val mmprojSha256: String? = null,
    val mmprojSizeInBytes: Long? = null,
    val requirement: String,
)

@Immutable
data class DownloadLocalModelConfigurationUi(
    val id: String = "",
    val localModelId: String,
    val displayName: String,
    val maxTokens: Int,
    val contextWindow: Int,
    val temperature: Double,
    val topP: Double,
    val topK: Int?,
    val minP: Double = 0.0,
    val repetitionPenalty: Double,
    val thinkingEnabled: Boolean = false,
    val reasoningBudget: Int,
    val systemPrompt: String,
    val isSystemPreset: Boolean = false,
    val defaultAssignments: List<String> = emptyList(),
)

fun DownloadModelsResult.toUi(): DownloadModelsResultUi =
    DownloadModelsResultUi(
        allModels = allModels.mapKeys { (type, _) -> type.name }.mapValues { (_, asset) -> asset.toUi() },
        utilityAssets = utilityAssets.map { it.toUi() },
        modelsToDownload = modelsToDownload.map { it.toUi() },
        scanResult = scanResult.toUi(),
        optionalModelsToDownload = optionalModelsToDownload.map { it.toUi() },
        availableToRedownload = availableToRedownload.map { it.toUi() },
        imageGenerationPackMemberSha256s = imageGenerationPackMemberSha256s,
        imageEditPackMemberSha256s = imageEditPackMemberSha256s,
    )

/**
 * The domain result a [DownloadModelsResultUi] carries, or the empty
 * fallback when no result was supplied (ENC-781). This resolution is
 * the one place the Route's ViewModel factory argument is built, so
 * the composable host never maps UI models back to domain or
 * constructs domain results itself (ENC-1047).
 */
fun DownloadModelsResultUi?.toDomainOrFallback(): DownloadModelsResult =
    this?.toDomain() ?: fallbackDownloadModelsResult()

/** Empty scan result used when no models-result argument was supplied (ENC-781). */
private fun fallbackDownloadModelsResult(): DownloadModelsResult =
    DownloadModelsResult(
        allModels = emptyMap(),
        modelsToDownload = emptyList(),
        scanResult =
            ModelScanResult(
                missingModels = emptyList(),
                partialDownloads = emptyMap(),
                allValid = true,
            ),
    )

fun DownloadModelsResultUi.toDomain(): DownloadModelsResult =
    DownloadModelsResult(
        allModels =
            allModels.entries.mapNotNull { (name, asset) ->
                asset.toDomainOrNull()?.let { ModelType.valueOf(name) to it }
            }.toMap(),
        utilityAssets = utilityAssets.mapNotNull { it.toDomainOrNull() },
        modelsToDownload = modelsToDownload.mapNotNull { it.toDomainOrNull() },
        scanResult = scanResult.toDomain(),
        optionalModelsToDownload = optionalModelsToDownload.mapNotNull { it.toDomainOrNull() },
        availableToRedownload = availableToRedownload.mapNotNull { it.toDomainOrNull() },
        imageGenerationPackMemberSha256s = imageGenerationPackMemberSha256s,
        imageEditPackMemberSha256s = imageEditPackMemberSha256s,
    )

private fun ModelScanResult.toUi(): ModelScanResultUi =
    ModelScanResultUi(
        missingModels = missingModels.map { it.toUi() },
        partialDownloads = partialDownloads,
        allValid = allValid,
        directoryError = directoryError,
        invalidModels = invalidModels.map { it.toUi() },
        localZipInstallModels = localZipInstallModels.map { it.toUi() },
    )

private fun ModelScanResultUi.toDomain(): ModelScanResult =
    ModelScanResult(
        missingModels = missingModels.mapNotNull { it.toDomainOrNull() },
        partialDownloads = partialDownloads,
        allValid = allValid,
        directoryError = directoryError,
        invalidModels = invalidModels.mapNotNull { it.toDomainOrNull() },
        localZipInstallModels = localZipInstallModels.mapNotNull { it.toDomainOrNull() },
    )

private fun LocalModelAsset.toUi(): DownloadLocalModelAssetUi =
    DownloadLocalModelAssetUi(
        metadata = metadata.toUi(),
        configurations = configurations.map { it.toUi() },
    )

/**
 * Drops assets whose non-null utilityType no longer resolves (retired types),
 * instead of reclassifying a utility asset as a non-utility slot model.
 */
private fun DownloadLocalModelAssetUi.toDomainOrNull(): LocalModelAsset? {
    if (metadata.utilityType != null && UtilityType.fromApiValue(metadata.utilityType) == null) {
        return null
    }
    return LocalModelAsset(
        metadata = metadata.toDomain(),
        configurations = configurations.map { it.toDomain() },
    )
}

private fun LocalModelMetadata.toUi(): DownloadLocalModelMetadataUi =
    DownloadLocalModelMetadataUi(
        id = id.value,
        displayName = displayName,
        huggingFaceModelName = huggingFaceModelName,
        huggingFacePath = huggingFacePath,
        remoteFileName = remoteFileName,
        localFileName = localFileName,
        sha256 = sha256,
        sizeInBytes = sizeInBytes,
        modelFileFormat = modelFileFormat.name,
        source = source.name,
        utilityType = utilityType?.name,
        isMultimodal = isMultimodal,
        mmprojRemoteFileName = mmprojRemoteFileName,
        mmprojLocalFileName = mmprojLocalFileName,
        mmprojSha256 = mmprojSha256,
        mmprojSizeInBytes = mmprojSizeInBytes,
        requirement = requirement.name,
    )

private fun DownloadLocalModelMetadataUi.toDomain(): LocalModelMetadata =
    LocalModelMetadata(
        id = LocalModelId(id),
        displayName = displayName,
        huggingFaceModelName = huggingFaceModelName,
        huggingFacePath = huggingFacePath,
        remoteFileName = remoteFileName,
        localFileName = localFileName,
        sha256 = sha256,
        sizeInBytes = sizeInBytes,
        modelFileFormat = ModelFileFormat.valueOf(modelFileFormat),
        source = DownloadSource.valueOf(source),
        // Canonical lenient UtilityType parser (name or apiValue); retired
        // names resolve to null here, and toDomainOrNull drops those assets.
        utilityType = UtilityType.fromApiValue(utilityType),
        isMultimodal = isMultimodal,
        mmprojRemoteFileName = mmprojRemoteFileName,
        mmprojLocalFileName = mmprojLocalFileName,
        mmprojSha256 = mmprojSha256,
        mmprojSizeInBytes = mmprojSizeInBytes,
        requirement = CatalogAssetRequirement.valueOf(requirement),
    )

private fun LocalModelConfiguration.toUi(): DownloadLocalModelConfigurationUi =
    DownloadLocalModelConfigurationUi(
        id = id.value,
        localModelId = localModelId.value,
        displayName = displayName,
        maxTokens = maxTokens,
        contextWindow = contextWindow,
        temperature = temperature,
        topP = topP,
        topK = topK,
        minP = minP,
        repetitionPenalty = repetitionPenalty,
        thinkingEnabled = thinkingEnabled,
        reasoningBudget = reasoningBudget,
        systemPrompt = systemPrompt,
        isSystemPreset = isSystemPreset,
        defaultAssignments = defaultAssignments.map { it.name },
    )

private fun DownloadLocalModelConfigurationUi.toDomain(): LocalModelConfiguration =
    LocalModelConfiguration(
        id = LocalModelConfigurationId(id),
        localModelId = LocalModelId(localModelId),
        displayName = displayName,
        maxTokens = maxTokens,
        contextWindow = contextWindow,
        temperature = temperature,
        topP = topP,
        topK = topK,
        minP = minP,
        repetitionPenalty = repetitionPenalty,
        thinkingEnabled = thinkingEnabled,
        reasoningBudget = reasoningBudget,
        systemPrompt = systemPrompt,
        isSystemPreset = isSystemPreset,
        defaultAssignments = defaultAssignments.map { ModelType.valueOf(it) },
    )
