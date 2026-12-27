package com.browntowndev.enclave.core.testing.download

import com.browntowndev.enclave.application.usecase.byok.ClearDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCaseImpl
import com.browntowndev.enclave.application.usecase.download.ExecuteInFeaturePackActionUseCase
import com.browntowndev.enclave.application.usecase.download.InFeatureOptionalPackUseCases
import com.browntowndev.enclave.application.usecase.download.ObserveFailedDownloadShasUseCase
import com.browntowndev.enclave.application.usecase.download.ObserveInFeatureOptionalPackPromptUseCase
import com.browntowndev.enclave.application.usecase.download.ResolveModelCatalogUseCase
import com.browntowndev.enclave.application.usecase.download.VerifyModelPackCompletenessUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.ReDownloadModelPackUseCase
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeDownloadWorkSchedulerPort
import com.browntowndev.enclave.core.testing.FakeLocalImageGenerationCapability
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeModelConfigFetcher
import com.browntowndev.enclave.core.testing.FakeModelFileScanner
import com.browntowndev.enclave.core.testing.FakeModelPackVerifierPort
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.domain.model.download.FeaturePackScope
import com.browntowndev.enclave.domain.model.download.InFeatureOptionalPackPrompt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/** Fake in-feature optional-pack prompt observer/executor bundle for feature tests (ENC-862). */
class FakeInFeatureOptionalPackUseCases {
    val promptFlow = MutableStateFlow<InFeatureOptionalPackPrompt?>(null)
    val startDownloadCalls = mutableListOf<InFeatureOptionalPackPrompt>()
    val declineCalls = mutableListOf<String>()
    val repairCalls = mutableListOf<InFeatureOptionalPackPrompt>()
    val unassignCalls = mutableListOf<InFeatureOptionalPackPrompt>()
    var startDownloadFailure: Throwable? = null
    var declineFailure: Throwable? = null
    var repairFailure: Throwable? = null
    var unassignFailure: Throwable? = null

    private val defaultModelPort = FakeDefaultModelPort()
    private val decisionPort = FakeOptionalPackDecisionPort()
    private val modelFileScanner = FakeModelFileScanner()
    private val workScheduler = FakeDownloadWorkSchedulerPort()
    private val resolveCatalog = ResolveModelCatalogUseCase(FakeModelConfigFetcher())
    private val orchestrator = FakeModelDownloadOrchestrator()

    private fun observePromptFor(flow: Flow<InFeatureOptionalPackPrompt?>): ObserveInFeatureOptionalPackPromptUseCase =
        object : ObserveInFeatureOptionalPackPromptUseCase(
            resolveModelCatalog = resolveCatalog,
            getDefaultModels = GetDefaultModelsUseCaseImpl(defaultModelPort),
            localModelPort = FakeLocalModelPort(),
            modelFileScanner = modelFileScanner,
            verifyModelPackCompleteness =
                VerifyModelPackCompletenessUseCase(
                    FakeModelPackVerifierPort(),
                    resolveCatalog,
                    FakeLocalImageGenerationCapability(),
                ),
            capabilityPort = FakeLocalImageGenerationCapability(),
            optionalPackDecisionPort = decisionPort,
            observeFailedDownloadShas = ObserveFailedDownloadShasUseCase(orchestrator),
            modelDownloadOrchestrator = orchestrator,
        ) {
            override fun invoke(scope: FeaturePackScope): Flow<InFeatureOptionalPackPrompt?> = flow
        }

    val observePrompt: ObserveInFeatureOptionalPackPromptUseCase = observePromptFor(promptFlow)

    /** Bundle whose prompt observation collects [flow] instead of [promptFlow]. */
    fun bundleWithFlow(flow: Flow<InFeatureOptionalPackPrompt?>): InFeatureOptionalPackUseCases =
        InFeatureOptionalPackUseCases(
            observePrompt = observePromptFor(flow),
            executeAction = executeAction,
        )

    val executeAction: ExecuteInFeaturePackActionUseCase =
        object : ExecuteInFeaturePackActionUseCase(
            optionalPackDecisionPort = decisionPort,
            modelFileScanner = modelFileScanner,
            downloadWorkScheduler = workScheduler,
            clearDefaultModel = ClearDefaultModelUseCase(defaultModelPort),
            reDownloadModelPack =
                ReDownloadModelPackUseCase(
                    downloadWorkScheduler = workScheduler,
                    verifyModelPackCompleteness =
                        VerifyModelPackCompletenessUseCase(
                            FakeModelPackVerifierPort(),
                            resolveCatalog,
                            FakeLocalImageGenerationCapability(),
                        ),
                    resolveModelCatalog = resolveCatalog,
                    optionalPackDecisionPort = decisionPort,
                ),
        ) {
            override suspend fun startDownload(prompt: InFeatureOptionalPackPrompt): Result<Unit> {
                startDownloadCalls += prompt
                return startDownloadFailure?.let { Result.failure(it) } ?: Result.success(Unit)
            }

            override suspend fun declineOffer(packId: String): Result<Unit> {
                declineCalls += packId
                return declineFailure?.let { Result.failure(it) } ?: Result.success(Unit)
            }

            override suspend fun repairPack(prompt: InFeatureOptionalPackPrompt): Result<Unit> {
                repairCalls += prompt
                return repairFailure?.let { Result.failure(it) } ?: Result.success(Unit)
            }

            override suspend fun unassignBrokenPack(prompt: InFeatureOptionalPackPrompt): Result<Unit> {
                unassignCalls += prompt
                return unassignFailure?.let { Result.failure(it) } ?: Result.success(Unit)
            }
        }

    val bundle: InFeatureOptionalPackUseCases =
        InFeatureOptionalPackUseCases(
            observePrompt = observePrompt,
            executeAction = executeAction,
        )
}
