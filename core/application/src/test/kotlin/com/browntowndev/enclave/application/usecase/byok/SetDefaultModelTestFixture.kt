package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.application.port.media.GpuCapabilityPort
import com.browntowndev.enclave.application.port.media.LocalImageGenerationCapabilityPort
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.usecase.download.ResolveModelCatalogUseCase
import com.browntowndev.enclave.application.usecase.download.VerifyModelPackCompletenessUseCase
import com.browntowndev.enclave.application.usecase.media.LocalStableDiffusionTargetResolver
import com.browntowndev.enclave.application.usecase.media.SelectLocalImageGenerationBackendUseCase
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeByokEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLocalEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeGpuCapability
import com.browntowndev.enclave.core.testing.FakeLocalImageGenerationCapability
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeModelConfigFetcher
import com.browntowndev.enclave.core.testing.FakeModelPackVerifierPort
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase
import com.browntowndev.enclave.core.testing.FakeLiveProvidedCatalogPort
import com.browntowndev.enclave.core.testing.FakeProvidedCatalogPort
import com.browntowndev.enclave.core.testing.FakeQnnModelDirectoryPort
import com.browntowndev.enclave.core.testing.FakeUtilityModelFile
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.download.ModelPackTestFixtures

/**
 * Shared [SetDefaultModelUseCaseImpl] construction for `SetDefaultModelUseCaseTest`
 * and `EnabledModelsUseCasesTest` so both build the impl with named arguments
 * from one place. Assign any fake before [build] to share that instance.
 */
internal class SetDefaultModelTestFixture(
    private val enabledModelsGuard: EnabledModelsGuard,
) {
    var defaultModelRepository: DefaultModelPort = FakeDefaultModelPort()
    var apiModelRepository: ApiModelPort = FakeApiModelPort()
    var localModelRepository: LocalModelPort = FakeLocalModelPort()
    var modelPackVerifierPort: FakeModelPackVerifierPort = FakeModelPackVerifierPort()
    var resolveModelCatalog: ResolveModelCatalogUseCase =
        ResolveModelCatalogUseCase(
            FakeModelConfigFetcher().apply {
                persistedCatalogResult = Result.success(ModelPackTestFixtures.parsedCatalog())
            },
        )
    var gpuCapabilityPort: GpuCapabilityPort = FakeGpuCapability()
    var capabilityPort: LocalImageGenerationCapabilityPort = FakeLocalImageGenerationCapability()
    var localStableDiffusionTargetResolver: LocalStableDiffusionTargetResolver? = null
    var optionalPackDecisionPort: OptionalPackDecisionPort = FakeOptionalPackDecisionPort()
    var qnnModelDirectoryPort: FakeQnnModelDirectoryPort = FakeQnnModelDirectoryPort()
    var providedCatalogPort: FakeProvidedCatalogPort =
        FakeProvidedCatalogPort(
            initialRoster =
                listOf(
                    ProvidedRosterModel(
                        modelId = "openai/gpt-5",
                        displayName = "OpenAI: GPT-5",
                        isMultimodal = true,
                        contextLength = 0,
                        promptUsdPerMillion = 0.0,
                        completionUsdPerMillion = 0.0,
                        supportsReasoning = false,
                    ),
                    ProvidedRosterModel(
                        modelId = "anthropic/claude-sonnet-4.5",
                        displayName = "Anthropic: Claude Sonnet 4.5",
                        isMultimodal = true,
                        contextLength = 0,
                        promptUsdPerMillion = 0.0,
                        completionUsdPerMillion = 0.0,
                        supportsReasoning = false,
                    ),
                ),
            initialDefaultEnabledModelIds = setOf("openai/gpt-5", "anthropic/claude-sonnet-4.5"),
        )
    var liveCatalogPort: FakeLiveProvidedCatalogPort =
        FakeLiveProvidedCatalogPort(initialCatalog = providedCatalogPort.snapshot.value.roster)
    var byokEnabledModelsPort: FakeByokEnabledModelsPort = FakeByokEnabledModelsPort()
    var localEnabledModelsPort: FakeLocalEnabledModelsPort = FakeLocalEnabledModelsPort()
    var byokEnabledModelsGuard: ByokEnabledModelsGuard = ByokEnabledModelsGuard(byokEnabledModelsPort)
    var localEnabledModelsGuard: LocalEnabledModelsGuard = LocalEnabledModelsGuard(localEnabledModelsPort)

    fun build(): SetDefaultModelUseCaseImpl =
        SetDefaultModelUseCaseImpl(
            defaultModelRepository = defaultModelRepository,
            apiModelRepository = apiModelRepository,
            localModelRepository = localModelRepository,
            verifyModelPackCompleteness =
                VerifyModelPackCompletenessUseCase(
                    modelPackVerifier = modelPackVerifierPort,
                    resolveModelCatalog = resolveModelCatalog,
                    capabilityPort = capabilityPort,
                ),
            resolveModelCatalog = resolveModelCatalog,
            gpuCapabilityPort = gpuCapabilityPort,
            capabilityPort = capabilityPort,
            localStableDiffusionTargetResolver =
                localStableDiffusionTargetResolver ?: LocalStableDiffusionTargetResolver(
                    localModelRepository = localModelRepository,
                    utilityModelFilePort = FakeUtilityModelFile(),
                    gpuCapabilityPort = gpuCapabilityPort,
                    capabilityPort = capabilityPort,
                    selectBackend = SelectLocalImageGenerationBackendUseCase(),
                    qnnModelDirectoryPort = qnnModelDirectoryPort,
                ),
            optionalPackDecisionPort = optionalPackDecisionPort,
            qnnModelDirectoryPort = qnnModelDirectoryPort,
            enabledModelsGuard = enabledModelsGuard,
            observeProvidedRoster = ObserveProvidedRosterUseCase(providedCatalogPort, liveCatalogPort),
            byokEnabledModelsGuard = byokEnabledModelsGuard,
            localEnabledModelsGuard = localEnabledModelsGuard,
        )
}
