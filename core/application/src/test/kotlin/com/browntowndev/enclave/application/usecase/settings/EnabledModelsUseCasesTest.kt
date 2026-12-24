package com.browntowndev.enclave.application.usecase.settings

import app.cash.turbine.test
import com.browntowndev.enclave.application.port.repository.EnabledModelsPort
import com.browntowndev.enclave.application.usecase.byok.EnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelOutcome
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelTestFixture
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeProvidedCatalogPort
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.SeedEnabledModelsOutcome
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
import org.junit.jupiter.api.Assertions.assertNull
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
    fun `seed with empty starter ids returns EmptyStarterIds and leaves store unseeded`() =
        runTest {
            val enabledPort = FakeEnabledModelsPort()
            val seed = SeedEnabledModelsUseCase(EnabledModelsGuard(enabledPort), FakeDefaultModelPort(), FakeProvidedCatalogPort())

            assertEquals(SeedEnabledModelsOutcome.EmptyStarterIds, seed(starterModelIds = emptySet()))
            assertFalse(enabledPort.getState().isSeeded)
        }

    @Test
    fun `seed with blank-only starter ids returns EmptyStarterIds and leaves store unseeded`() =
        runTest {
            val enabledPort = FakeEnabledModelsPort()
            val seed = SeedEnabledModelsUseCase(EnabledModelsGuard(enabledPort), FakeDefaultModelPort(), FakeProvidedCatalogPort())

            assertEquals(SeedEnabledModelsOutcome.EmptyStarterIds, seed(starterModelIds = setOf("", "   ")))
            assertEquals(EnabledModelsState(), enabledPort.getState())
        }

    @Test
    fun `seed without ids uses the roster default-enabled set (ENC-1042)`() =
        runTest {
            val enabledPort = FakeEnabledModelsPort()
            val providedPort =
                FakeProvidedCatalogPort(
                    initialDefaultEnabledModelIds = setOf("openai/gpt-5", "google/gemini-3-flash-preview"),
                )
            val seed = SeedEnabledModelsUseCase(EnabledModelsGuard(enabledPort), FakeDefaultModelPort(), providedPort)

            assertEquals(SeedEnabledModelsOutcome.Seeded, seed())
            assertEquals(
                EnabledModelsState(
                    enabledModelIds = setOf("openai/gpt-5", "google/gemini-3-flash-preview"),
                    isSeeded = true,
                ),
                enabledPort.getState(),
            )
            // User toggles stay authoritative: a second seed never overwrites.
            assertEquals(SeedEnabledModelsOutcome.AlreadySeeded, seed())
        }

    @Test
    fun `seed unions active Provided assignments with normalized starter ids`() =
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
            val seed = SeedEnabledModelsUseCase(EnabledModelsGuard(enabledPort), defaultPort, FakeProvidedCatalogPort())

            assertEquals(
                SeedEnabledModelsOutcome.Seeded,
                seed(setOf("openai/gpt-5", " google/gemini-3-flash-preview ")),
            )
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
    fun `seed does not overwrite an already seeded store`() =
        runTest {
            val enabledPort =
                FakeEnabledModelsPort(
                    EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true),
                )
            val seed = SeedEnabledModelsUseCase(EnabledModelsGuard(enabledPort), FakeDefaultModelPort(), FakeProvidedCatalogPort())

            assertEquals(
                SeedEnabledModelsOutcome.AlreadySeeded,
                seed(setOf("anthropic/claude-sonnet-4.5")),
            )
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
    fun `setModelEnabled trims untrimmed model id before storing`() =
        runTest {
            val enabledPort = FakeEnabledModelsPort()
            val setEnabled = SetModelEnabledUseCase(EnabledModelsGuard(enabledPort), FakeDefaultModelPort())

            assertEquals(
                SetEnabledModelOutcome.Updated,
                setEnabled(modelId = " openai/gpt-5 ", enabled = true),
            )
            assertEquals(setOf("openai/gpt-5"), enabledPort.getState().enabledModelIds)
        }

    @Test
    fun `toggling an unseeded store emits exactly one state`() =
        runTest {
            val enabledPort = FakeEnabledModelsPort()
            val observe = ObserveEnabledModelsUseCase(enabledPort)
            val setEnabled = SetModelEnabledUseCase(EnabledModelsGuard(enabledPort), FakeDefaultModelPort())

            observe().test {
                assertEquals(EnabledModelsState(), awaitItem())
                assertEquals(
                    SetEnabledModelOutcome.Updated,
                    setEnabled(
                        modelId = "openai/gpt-5",
                        enabled = false,
                        baselineModelIds = setOf("openai/gpt-5", "anthropic/claude-sonnet-4.5"),
                    ),
                )
                assertEquals(
                    EnabledModelsState(enabledModelIds = setOf("anthropic/claude-sonnet-4.5"), isSeeded = true),
                    awaitItem(),
                )
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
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
            val gatedPort = GatedEnabledModelsPort(delegate)
            val guard = EnabledModelsGuard(gatedPort)
            val defaultPort = FakeDefaultModelPort()
            val setEnabled = SetModelEnabledUseCase(guard, defaultPort)
            val setDefault =
                SetDefaultModelTestFixture(enabledModelsGuard = guard).apply {
                    defaultModelRepository = defaultPort
                }.build()

            coroutineScope {
                val assignJob =
                    async {
                        setDefault(ModelType.FAST, DefaultModelTarget.Provided("openai/gpt-5"))
                    }
                gatedPort.firstReadStarted.await()
                val disableJob =
                    async {
                        setEnabled("openai/gpt-5", enabled = false)
                    }
                kotlinx.coroutines.yield()
                gatedPort.releaseFirstRead.complete(Unit)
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

    @Test
    fun `disable first then assign of disabled model is rejected under shared guard`() =
        runTest {
            val delegate =
                FakeEnabledModelsPort(
                    EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true),
                )
            val gatedPort = GatedEnabledModelsPort(delegate)
            val guard = EnabledModelsGuard(gatedPort)
            val defaultPort = FakeDefaultModelPort()
            val setEnabled = SetModelEnabledUseCase(guard, defaultPort)
            val setDefault =
                SetDefaultModelTestFixture(enabledModelsGuard = guard).apply {
                    defaultModelRepository = defaultPort
                }.build()

            coroutineScope {
                val disableJob =
                    async {
                        setEnabled("openai/gpt-5", enabled = false)
                    }
                gatedPort.firstReadStarted.await()
                val assignJob =
                    async {
                        setDefault(ModelType.FAST, DefaultModelTarget.Provided("openai/gpt-5"))
                    }
                kotlinx.coroutines.yield()
                gatedPort.releaseFirstRead.complete(Unit)
                val results = awaitAll(disableJob, assignJob)

                assertEquals(SetEnabledModelOutcome.Updated, results[0])
                assertTrue(results[1] is SetDefaultModelOutcome.InvalidAssignment)
                assertNull(defaultPort.getDefault(ModelType.FAST)?.providedModelId)
                assertFalse("openai/gpt-5" in delegate.getState().enabledModelIds)
            }
        }

    /** Port delegating to [delegate] whose first state read blocks until released. */
    private class GatedEnabledModelsPort(
        private val delegate: FakeEnabledModelsPort,
    ) : EnabledModelsPort {
        val firstReadStarted = CompletableDeferred<Unit>()
        val releaseFirstRead = CompletableDeferred<Unit>()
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
            unseededBaselineIds: Set<String>,
        ) = delegate.setModelEnabled(
            modelId = modelId,
            enabled = enabled,
            unseededBaselineIds = unseededBaselineIds,
        )

        override suspend fun seedIfUnseeded(starterModelIds: Set<String>): SeedEnabledModelsOutcome =
            delegate.seedIfUnseeded(starterModelIds)

        override suspend fun clear() = delegate.clear()
    }
}
