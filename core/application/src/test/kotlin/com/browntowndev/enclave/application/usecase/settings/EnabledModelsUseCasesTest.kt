package com.browntowndev.enclave.application.usecase.settings

import app.cash.turbine.test
import com.browntowndev.enclave.application.port.repository.EnabledModelsPort
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelOutcome
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCaseImpl
import com.browntowndev.enclave.application.usecase.download.ResolveModelCatalogUseCase
import com.browntowndev.enclave.application.usecase.download.VerifyModelPackCompletenessUseCase
import com.browntowndev.enclave.application.usecase.media.LocalStableDiffusionTargetResolver
import com.browntowndev.enclave.application.usecase.media.SelectLocalImageGenerationBackendUseCase
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeGpuCapability
import com.browntowndev.enclave.core.testing.FakeLocalImageGenerationCapability
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeModelConfigFetcher
import com.browntowndev.enclave.core.testing.FakeModelPackVerifierPort
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.core.testing.FakeQnnModelDirectoryPort
import com.browntowndev.enclave.core.testing.FakeUtilityModelFile
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.SetEnabledModelOutcome
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import kotlin.test.assertFailsWith

class EnabledModelsUseCasesTest {
    @Test
    fun `observe streams initial unseeded state and subsequent updates`() =
        runTest {
            val enabledPort = FakeEnabledModelsPort()
            val defaultPort = FakeDefaultModelPort()
            val observe = ObserveEnabledModelsUseCase(enabledPort)
            val setEnabled = SetModelEnabledUseCase(EnabledModelsGuard(enabledPort), defaultPort)

            observe().test {
                assertEquals(EnabledModelsState(), awaitItem())
                assertEquals(SetEnabledModelOutcome.Updated, setEnabled("openai/gpt-5", enabled = true))
                assertEquals(
                    EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true),
                    awaitItem(),
                )
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `seedIfUnseeded leaves store unseeded when starter ids are empty`() =
        runTest {
            val enabledPort = FakeEnabledModelsPort()
            val seed = SeedEnabledModelsUseCase(EnabledModelsGuard(enabledPort), FakeDefaultModelPort())

            assertFalse(seed(emptySet()))
            assertFalse(enabledPort.getState().isSeeded)
        }

    @Test
    fun `seedIfUnseeded unions active Provided assignments with normalized starter ids`() =
        runTest {
            val enabledPort = FakeEnabledModelsPort()
            val defaultPort =
                FakeDefaultModelPort().apply {
                    seed(
                        listOf(
                            DefaultModelAssignment.fromTarget(
                                ModelType.MAIN,
                                DefaultModelTarget.Provided("deepseek/deepseek-chat-v3.1"),
                            ),
                        ),
                    )
                }
            val seed = SeedEnabledModelsUseCase(EnabledModelsGuard(enabledPort), defaultPort)

            assertTrue(seed(setOf("openai/gpt-5", " google/gemini-3-flash-preview ")))
            assertEquals(
                EnabledModelsState(
                    enabledModelIds =
                        setOf("openai/gpt-5", "google/gemini-3-flash-preview", "deepseek/deepseek-chat-v3.1"),
                    isSeeded = true,
                ),
                enabledPort.getState(),
            )
        }

    @Test
    fun `seedIfUnseeded does not overwrite an already seeded store`() =
        runTest {
            val enabledPort =
                FakeEnabledModelsPort(
                    EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true),
                )
            val seed = SeedEnabledModelsUseCase(EnabledModelsGuard(enabledPort), FakeDefaultModelPort())

            assertFalse(seed(setOf("anthropic/claude-sonnet-4.5")))
            assertEquals(setOf("openai/gpt-5"), enabledPort.getState().enabledModelIds)
        }

    @Test
    fun `setModelEnabled rejects blank model id`() =
        runTest {
            val enabledPort = FakeEnabledModelsPort()
            val setEnabled = SetModelEnabledUseCase(EnabledModelsGuard(enabledPort), FakeDefaultModelPort())

            assertEquals(SetEnabledModelOutcome.InvalidModelId, setEnabled("   ", enabled = true))
            assertFalse(enabledPort.getState().isSeeded)
        }

    @Test
    fun `setModelEnabled blocks disabling actively assigned Provided model`() =
        runTest {
            val enabledPort =
                FakeEnabledModelsPort(
                    EnabledModelsState(
                        enabledModelIds = setOf("openai/gpt-5", "anthropic/claude-sonnet-4.5"),
                        isSeeded = true,
                    ),
                )
            val defaultPort =
                FakeDefaultModelPort().apply {
                    seed(
                        listOf(
                            DefaultModelAssignment.fromTarget(ModelType.FAST, DefaultModelTarget.Provided("openai/gpt-5")),
                            DefaultModelAssignment.fromTarget(ModelType.MAIN, DefaultModelTarget.Provided("openai/gpt-5")),
                        ),
                    )
                }
            val setEnabled = SetModelEnabledUseCase(EnabledModelsGuard(enabledPort), defaultPort)

            assertEquals(
                SetEnabledModelOutcome.BlockedByActiveAssignments(setOf(ModelType.FAST, ModelType.MAIN)),
                setEnabled("openai/gpt-5", enabled = false),
            )
            assertTrue("openai/gpt-5" in enabledPort.getState().enabledModelIds)
        }

    @Test
    fun `setModelEnabled disables unassigned model without disturbing other enabled models`() =
        runTest {
            val enabledPort =
                FakeEnabledModelsPort(
                    EnabledModelsState(
                        enabledModelIds = setOf("openai/gpt-5", "anthropic/claude-sonnet-4.5"),
                        isSeeded = true,
                    ),
                )
            val setEnabled = SetModelEnabledUseCase(EnabledModelsGuard(enabledPort), FakeDefaultModelPort())

            assertEquals(SetEnabledModelOutcome.Updated, setEnabled("anthropic/claude-sonnet-4.5", enabled = false))
            assertEquals(setOf("openai/gpt-5"), enabledPort.getState().enabledModelIds)
        }

    @Test
    fun `setModelEnabled disable on unseeded store preserves remaining baseline and active assignments`() =
        runTest {
            val enabledPort = FakeEnabledModelsPort()
            val defaultPort =
                FakeDefaultModelPort().apply {
                    seed(
                        listOf(
                            DefaultModelAssignment.fromTarget(
                                ModelType.MAIN,
                                DefaultModelTarget.Provided("deepseek/deepseek-chat-v3.1"),
                            ),
                        ),
                    )
                }
            val setEnabled = SetModelEnabledUseCase(EnabledModelsGuard(enabledPort), defaultPort)

            val outcome =
                setEnabled(
                    modelId = "anthropic/claude-sonnet-4.5",
                    enabled = false,
                    baselineModelIds = setOf("openai/gpt-5", "anthropic/claude-sonnet-4.5"),
                )

            assertEquals(SetEnabledModelOutcome.Updated, outcome)
            assertEquals(
                EnabledModelsState(
                    enabledModelIds = setOf("openai/gpt-5", "deepseek/deepseek-chat-v3.1"),
                    isSeeded = true,
                ),
                enabledPort.getState(),
            )
        }

    @Test
    fun `setModelEnabled enable on unseeded store preserves active Provided assignments`() =
        runTest {
            val enabledPort = FakeEnabledModelsPort()
            val defaultPort =
                FakeDefaultModelPort().apply {
                    seed(
                        listOf(
                            DefaultModelAssignment.fromTarget(
                                ModelType.MAIN,
                                DefaultModelTarget.Provided("deepseek/deepseek-chat-v3.1"),
                            ),
                        ),
                    )
                }
            val setEnabled = SetModelEnabledUseCase(EnabledModelsGuard(enabledPort), defaultPort)

            val outcome = setEnabled(modelId = "openai/gpt-5", enabled = true)

            assertEquals(SetEnabledModelOutcome.Updated, outcome)
            assertEquals(
                EnabledModelsState(
                    enabledModelIds = setOf("deepseek/deepseek-chat-v3.1", "openai/gpt-5"),
                    isSeeded = true,
                ),
                enabledPort.getState(),
            )
        }

    @Test
    fun `setModelEnabled disable on unseeded store with empty baseline marks seeded empty`() =
        runTest {
            val enabledPort = FakeEnabledModelsPort()
            val setEnabled = SetModelEnabledUseCase(EnabledModelsGuard(enabledPort), FakeDefaultModelPort())
            val isEnabled = IsModelEnabledUseCase(enabledPort)

            val outcome = setEnabled(modelId = "openai/gpt-5", enabled = false)

            assertEquals(SetEnabledModelOutcome.Updated, outcome)
            assertEquals(EnabledModelsState(enabledModelIds = emptySet(), isSeeded = true), enabledPort.getState())
            assertFalse(isEnabled("openai/gpt-5", fallbackCatalogIds = setOf("openai/gpt-5")))
        }

    @Test
    fun `setModelEnabled propagates port failures`() =
        runTest {
            val boom = IOException("datastore read failed")
            val enabledPort = FakeEnabledModelsPort().apply { failure = boom }
            val setEnabled = SetModelEnabledUseCase(EnabledModelsGuard(enabledPort), FakeDefaultModelPort())

            assertSame(boom, assertFailsWith<IOException> { setEnabled("openai/gpt-5", enabled = true) })
        }

    @Test
    fun `isModelEnabled uses fallback when unseeded`() =
        runTest {
            val isEnabled = IsModelEnabledUseCase(FakeEnabledModelsPort())
            val fallback = setOf("openai/gpt-5")

            assertTrue(isEnabled("openai/gpt-5", fallback))
            assertFalse(isEnabled("google/gemini-3-flash-preview", fallback))
        }

    @Test
    fun `isModelEnabled ignores fallback once seeded`() =
        runTest {
            val enabledPort =
                FakeEnabledModelsPort(
                    EnabledModelsState(enabledModelIds = setOf("google/gemini-3-flash-preview"), isSeeded = true),
                )
            val isEnabled = IsModelEnabledUseCase(enabledPort)
            val fallback = setOf("openai/gpt-5")

            assertFalse(isEnabled("openai/gpt-5", fallback))
            assertTrue(isEnabled("google/gemini-3-flash-preview", fallback))
        }

    @Test
    fun `disable and assign serialize under shared EnabledModelsGuard`() =
        runTest {
            val delegate =
                FakeEnabledModelsPort(
                    EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true),
                )
            val firstReadStarted = CompletableDeferred<Unit>()
            val releaseFirstRead = CompletableDeferred<Unit>()
            val gatedPort =
                object : EnabledModelsPort {
                    private var gatedOnce = false

                    override fun observeState(): Flow<EnabledModelsState> = delegate.observeState()

                    override suspend fun getState(): EnabledModelsState {
                        if (!gatedOnce) {
                            gatedOnce = true
                            firstReadStarted.complete(Unit)
                            releaseFirstRead.await()
                        }
                        return delegate.getState()
                    }

                    override suspend fun setModelEnabled(
                        modelId: String,
                        enabled: Boolean,
                    ) = delegate.setModelEnabled(modelId, enabled)

                    override suspend fun seedIfUnseeded(starterModelIds: Set<String>): Boolean =
                        delegate.seedIfUnseeded(starterModelIds)

                    override suspend fun clear() = delegate.clear()
                }
            val guard = EnabledModelsGuard(gatedPort)
            val defaultPort = FakeDefaultModelPort()
            val setEnabled = SetModelEnabledUseCase(guard, defaultPort)
            val resolveModelCatalog = ResolveModelCatalogUseCase(FakeModelConfigFetcher())
            val capabilityPort = FakeLocalImageGenerationCapability()
            val setDefault =
                SetDefaultModelUseCaseImpl(
                    defaultModelRepository = defaultPort,
                    apiModelRepository = FakeApiModelPort(),
                    localModelRepository = FakeLocalModelPort(),
                    verifyModelPackCompleteness =
                        VerifyModelPackCompletenessUseCase(FakeModelPackVerifierPort(), resolveModelCatalog, capabilityPort),
                    resolveModelCatalog = resolveModelCatalog,
                    gpuCapabilityPort = FakeGpuCapability(),
                    capabilityPort = capabilityPort,
                    localStableDiffusionTargetResolver =
                        LocalStableDiffusionTargetResolver(
                            FakeLocalModelPort(),
                            FakeUtilityModelFile(),
                            FakeGpuCapability(),
                            capabilityPort,
                            SelectLocalImageGenerationBackendUseCase(),
                            FakeQnnModelDirectoryPort(),
                        ),
                    optionalPackDecisionPort = FakeOptionalPackDecisionPort(),
                    qnnModelDirectoryPort = FakeQnnModelDirectoryPort(),
                    enabledModelsGuard = guard,
                )

            coroutineScope {
                val assignJob =
                    async {
                        setDefault(ModelType.FAST, DefaultModelTarget.Provided("openai/gpt-5"))
                    }
                firstReadStarted.await()
                val disableJob =
                    async {
                        setEnabled("openai/gpt-5", enabled = false)
                    }
                kotlinx.coroutines.yield()
                releaseFirstRead.complete(Unit)
                val results = awaitAll(assignJob, disableJob)

                assertEquals(SetDefaultModelOutcome.Success, results[0])
                assertEquals(
                    SetEnabledModelOutcome.BlockedByActiveAssignments(setOf(ModelType.FAST)),
                    results[1],
                )
                assertEquals("openai/gpt-5", defaultPort.getDefault(ModelType.FAST)?.providedModelId)
                assertTrue("openai/gpt-5" in delegate.getState().enabledModelIds)
            }
        }
}
