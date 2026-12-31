package com.browntowndev.enclave.testing

import kotlinx.coroutines.Dispatchers

import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeLocalEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeGpuCapability
import com.browntowndev.enclave.core.testing.FakeLocalImageGenerationCapability
import com.browntowndev.enclave.core.testing.FakeModelConfigFetcher
import com.browntowndev.enclave.core.testing.FakeQnnPackInstaller
import com.browntowndev.enclave.core.testing.FakeSnapdragonTier
import com.browntowndev.enclave.core.testing.FakeUtilityModelPort
import com.browntowndev.enclave.core.testing.download.FakeModelDownloadOrchestrator
import com.browntowndev.enclave.core.testing.FakeModelFileScanner
import com.browntowndev.enclave.core.testing.FakeTransactionProvider
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.application.usecase.download.CheckModelEligibilityUseCase
import com.browntowndev.enclave.application.usecase.download.CheckModelsUseCase
import com.browntowndev.enclave.application.usecase.download.InitializeModelsUseCase
import com.browntowndev.enclave.application.usecase.download.ResolveSd15QnnPackCatalogAssetUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.SyncLocalModelRegistryUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.SyncUtilityModelRegistryUseCase
import com.browntowndev.enclave.application.usecase.security.StartCloudSyncListeningUseCase
import com.browntowndev.enclave.application.usecase.security.StartCloudSyncResult
import kotlinx.coroutines.delay

/**
 * Recording fakes for MainViewModel's concrete use-case dependencies (ENC-28).
 * Each subclasses the real use case (opened for testability) with dummy
 * collaborators and overrides invoke with test-controlled behavior, replacing
 * the MockK stubs these tests used before.
 */

fun emptyModelsResult(): DownloadModelsResult =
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

class FakeInitializeModelsUseCase(
    private val events: MutableList<String>? = null,
) : InitializeModelsUseCase(
        FakeModelConfigFetcher(),
        FakeActiveModelProvider(),
        SyncLocalModelRegistryUseCase(
            FakeLocalModelPort(),
            FakeDefaultModelPort(),
            FakeTransactionProvider(),
            FakeLocalEnabledModelsPort(),
        ),
        FakeLocalModelPort(),
        FakeModelDownloadOrchestrator(),
        CheckModelsUseCase(
            FakeModelFileScanner(),
            CheckModelEligibilityUseCase(),
        ),
        SyncUtilityModelRegistryUseCase(FakeUtilityModelPort()),
        FakeGpuCapability(),
        FakeLocalImageGenerationCapability(),
        ResolveSd15QnnPackCatalogAssetUseCase(FakeSnapdragonTier()),
        FakeQnnPackInstaller(),
        com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort(),
        com.browntowndev.enclave.application.usecase.modelconfig.PruneStaleLocalModelsUseCase(
            FakeLocalModelPort(),
            FakeDefaultModelPort(),
            FakeModelFileScanner(),
        ),
    ioDispatcher = Dispatchers.IO,
    ) {
    var result: DownloadModelsResult = emptyModelsResult()
    var delayMs: Long = 0
    var callCount = 0

    override suspend fun invoke(): DownloadModelsResult {
        callCount++
        events?.add("initModels")
        if (delayMs > 0) delay(delayMs)
        return result
    }
}






class FakeStartCloudSyncListeningUseCase(
    private val events: MutableList<String>? = null,
) : StartCloudSyncListeningUseCase(
        FakeCloudSyncPort(),
        com.browntowndev.enclave.core.testing.FakeEntitlementPort(),
    ) {
    val calls = mutableListOf<Boolean>()
    var result: StartCloudSyncResult = StartCloudSyncResult.Started

    override suspend fun invoke(
        uploadLocalFirst: Boolean,
        onProgress: (suspend (com.browntowndev.enclave.domain.model.sync.CloudSyncReplayProgress) -> Unit)?,
    ): StartCloudSyncResult {
        calls += uploadLocalFirst
        events?.add("startSync")
        return result
    }
}

/** Recording biometric cipher double: the canonical :core:support:testing fake. */
typealias FakeBiometricCipherPort = com.browntowndev.enclave.core.testing.FakeBiometricCipherPort

/** Recording [ViewModelErrorHandler] double: the canonical :core:support:testing fake. */
typealias FakeViewModelErrorHandler = com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
