package com.browntowndev.enclave.core.infrastructure.data.repository

import app.cash.turbine.test
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.browntowndev.enclave.application.port.repository.EnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeEnabledModelsPort
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.SeedEnabledModelsOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Path
import kotlin.test.assertFailsWith

/** Shared contract tests ensuring [DataStoreEnabledModelsRepository] and [FakeEnabledModelsPort] stay in lockstep. */
abstract class EnabledModelsPortContractTest {
    protected abstract fun createPort(
        scope: CoroutineScope,
        name: String,
    ): EnabledModelsPort

    @Test
    fun `fresh store is unseeded with empty id set`() =
        runTest {
            val port = createPort(backgroundScope, "fresh")

            assertEquals(EnabledModelsState(enabledModelIds = emptySet(), isSeeded = false), port.getState())
        }

    @Test
    fun `seedIfUnseeded writes normalized ids once`() =
        runTest {
            val port = createPort(backgroundScope, "seed-once")

            assertEquals(
                SeedEnabledModelsOutcome.Seeded,
                port.seedIfUnseeded(starterModelIds = setOf(" openai/gpt-5 ", "google/gemini-3-flash-preview", " ")),
            )
            assertEquals(
                EnabledModelsState(
                    enabledModelIds = setOf("openai/gpt-5", "google/gemini-3-flash-preview"),
                    isSeeded = true,
                ),
                port.getState(),
            )
        }

    @Test
    fun `concurrent seedIfUnseeded with same ids seeds exactly once`() =
        runTest {
            val port = createPort(backgroundScope, "seed-concurrent-same-set")
            val starterIds = setOf("openai/gpt-5", "google/gemini-3-flash-preview")

            val outcomes =
                coroutineScope {
                    val first = async { port.seedIfUnseeded(starterModelIds = starterIds) }
                    val second = async { port.seedIfUnseeded(starterModelIds = starterIds) }
                    setOf(first.await(), second.await())
                }

            assertEquals(
                setOf(SeedEnabledModelsOutcome.Seeded, SeedEnabledModelsOutcome.AlreadySeeded),
                outcomes,
            )
            assertEquals(
                EnabledModelsState(enabledModelIds = starterIds, isSeeded = true),
                port.getState(),
            )
        }

    @Test
    fun `seedIfUnseeded does not overwrite later edits`() =
        runTest {
            val port = createPort(backgroundScope, "seed-no-overwrite")
            port.seedIfUnseeded(starterModelIds = setOf("openai/gpt-5"))

            assertEquals(
                SeedEnabledModelsOutcome.AlreadySeeded,
                port.seedIfUnseeded(starterModelIds = setOf("anthropic/claude-sonnet-4.5")),
            )
            assertEquals(
                EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true),
                port.getState(),
            )
        }

    @Test
    fun `seedIfUnseeded does not reseed empty seeded state`() =
        runTest {
            val port = createPort(backgroundScope, "seed-empty-seeded")
            port.seedIfUnseeded(starterModelIds = setOf("openai/gpt-5"))
            port.setModelEnabled(modelId = "openai/gpt-5", enabled = false)

            assertEquals(
                SeedEnabledModelsOutcome.AlreadySeeded,
                port.seedIfUnseeded(starterModelIds = setOf("openai/gpt-5")),
            )
            assertEquals(EnabledModelsState(enabledModelIds = emptySet(), isSeeded = true), port.getState())
        }

    @Test
    fun `seedIfUnseeded with empty starter ids stays unseeded`() =
        runTest {
            val port = createPort(backgroundScope, "seed-empty")

            assertEquals(
                SeedEnabledModelsOutcome.EmptyStarterIds,
                port.seedIfUnseeded(starterModelIds = emptySet()),
            )
            assertEquals(EnabledModelsState(enabledModelIds = emptySet(), isSeeded = false), port.getState())
        }

    @Test
    fun `seedIfUnseeded with blank-only starter ids stays unseeded`() =
        runTest {
            val port = createPort(backgroundScope, "seed-blank")

            assertEquals(
                SeedEnabledModelsOutcome.EmptyStarterIds,
                port.seedIfUnseeded(starterModelIds = setOf("", "   ")),
            )
            assertEquals(EnabledModelsState(enabledModelIds = emptySet(), isSeeded = false), port.getState())
        }

    @Test
    fun `setModelEnabled enable adds id and marks seeded`() =
        runTest {
            val port = createPort(backgroundScope, "toggle-enable")

            port.setModelEnabled(modelId = "anthropic/claude-sonnet-4.5", enabled = true)

            assertEquals(
                EnabledModelsState(enabledModelIds = setOf("anthropic/claude-sonnet-4.5"), isSeeded = true),
                port.getState(),
            )
        }

    @Test
    fun `setModelEnabled disable removes id and stays seeded`() =
        runTest {
            val port = createPort(backgroundScope, "toggle-disable")
            port.setModelEnabled(modelId = "anthropic/claude-sonnet-4.5", enabled = true)

            port.setModelEnabled(modelId = "anthropic/claude-sonnet-4.5", enabled = false)

            assertEquals(EnabledModelsState(enabledModelIds = emptySet(), isSeeded = true), port.getState())
        }

    @Test
    fun `setModelEnabled applies unseeded baseline atomically with toggle`() =
        runTest {
            val port = createPort(backgroundScope, "toggle-baseline")

            port.setModelEnabled(
                modelId = "openai/gpt-5",
                enabled = false,
                unseededBaselineIds = setOf(" openai/gpt-5 ", "anthropic/claude-sonnet-4.5"),
            )

            assertEquals(
                EnabledModelsState(enabledModelIds = setOf("anthropic/claude-sonnet-4.5"), isSeeded = true),
                port.getState(),
            )
        }

    @Test
    fun `setModelEnabled ignores baseline once seeded`() =
        runTest {
            val port = createPort(backgroundScope, "toggle-seeded-baseline")
            port.seedIfUnseeded(starterModelIds = setOf("openai/gpt-5"))

            port.setModelEnabled(
                modelId = "anthropic/claude-sonnet-4.5",
                enabled = true,
                unseededBaselineIds = setOf("google/gemini-3-flash-preview"),
            )

            assertEquals(
                EnabledModelsState(
                    enabledModelIds = setOf("openai/gpt-5", "anthropic/claude-sonnet-4.5"),
                    isSeeded = true,
                ),
                port.getState(),
            )
        }

    @Test
    fun `setModelEnabled rejects blank id without mutating state`() =
        runTest {
            val port = createPort(backgroundScope, "toggle-blank")

            assertFailsWith<IllegalArgumentException> {
                port.setModelEnabled(modelId = "   ", enabled = true)
            }
            assertEquals(EnabledModelsState(enabledModelIds = emptySet(), isSeeded = false), port.getState())
        }

    @Test
    fun `setModelEnabled rejects untrimmed id without mutating state`() =
        runTest {
            val port = createPort(backgroundScope, "toggle-untrimmed")

            assertFailsWith<IllegalArgumentException> {
                port.setModelEnabled(modelId = " openai/gpt-5 ", enabled = true)
            }
            assertEquals(EnabledModelsState(enabledModelIds = emptySet(), isSeeded = false), port.getState())
        }

    @Test
    fun `clear resets ids and seeded marker`() =
        runTest {
            val port = createPort(backgroundScope, "clear")
            port.seedIfUnseeded(starterModelIds = setOf("openai/gpt-5"))
            assertTrue(port.observeState().first().isSeeded)

            port.clear()

            assertEquals(EnabledModelsState(enabledModelIds = emptySet(), isSeeded = false), port.getState())
        }
}

class DataStoreEnabledModelsRepositoryTest : EnabledModelsPortContractTest() {
    @TempDir
    lateinit var tempDir: Path

    override fun createPort(
        scope: CoroutineScope,
        name: String,
    ): EnabledModelsPort = DataStoreEnabledModelsRepository(createStore(scope, name))

    @Test
    fun `observeState emits on change and suppresses unchanged decoded state`() =
        runTest {
            val store = createStore(backgroundScope, "emissions")
            val repo = DataStoreEnabledModelsRepository(store)

            repo.observeState().test {
                assertEquals(EnabledModelsState(), awaitItem())

                repo.setModelEnabled(modelId = "openai/gpt-5", enabled = true, unseededBaselineIds = emptySet())
                assertEquals(
                    EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true),
                    awaitItem(),
                )

                // Unrelated preference write: decoded state is unchanged, so
                // distinctUntilChanged must suppress it. The next awaitItem
                // proves suppression by returning the following real change.
                store.edit { prefs -> prefs[booleanPreferencesKey("unrelated_marker")] = true }

                repo.setModelEnabled(
                    modelId = "anthropic/claude-sonnet-4.5",
                    enabled = true,
                    unseededBaselineIds = emptySet(),
                )
                assertEquals(
                    EnabledModelsState(
                        enabledModelIds = setOf("openai/gpt-5", "anthropic/claude-sonnet-4.5"),
                        isSeeded = true,
                    ),
                    awaitItem(),
                )
                cancelAndIgnoreRemainingEvents()
            }
        }

    private fun createStore(
        scope: CoroutineScope,
        name: String,
    ) = PreferenceDataStoreFactory.create(
        scope = scope,
        produceFile = { tempDir.resolve("$name.preferences_pb").toFile() },
    )
}

class FakeEnabledModelsPortContractTest : EnabledModelsPortContractTest() {
    override fun createPort(
        scope: CoroutineScope,
        name: String,
    ): EnabledModelsPort = FakeEnabledModelsPort()

    @Test
    fun `seed replaces persisted state immediately`() =
        runTest {
            val fake = FakeEnabledModelsPort(EnabledModelsState(setOf("openai/gpt-5"), isSeeded = true))
            val replacement = EnabledModelsState(setOf("google/gemini-3-flash-preview"), isSeeded = true)

            fake.seed(replacement)

            assertEquals(replacement, fake.getState())
        }

    @Test
    fun `configured failure is thrown by getState`() =
        runTest {
            val boom = IOException("storage unavailable")
            val fake = FakeEnabledModelsPort().apply { failure = boom }

            assertSame(boom, assertFailsWith<IOException> { fake.getState() })
        }

    @Test
    fun `configured failure is thrown by observeState`() =
        runTest {
            val boom = IOException("storage unavailable")
            val fake = FakeEnabledModelsPort().apply { failure = boom }

            assertSame(boom, assertFailsWith<IOException> { fake.observeState().first() })
        }

    @Test
    fun `configured failure is thrown by setModelEnabled`() =
        runTest {
            val boom = IOException("storage unavailable")
            val fake = FakeEnabledModelsPort().apply { failure = boom }

            assertSame(
                boom,
                assertFailsWith<IOException> {
                    fake.setModelEnabled(modelId = "openai/gpt-5", enabled = true, unseededBaselineIds = emptySet())
                },
            )
        }

    @Test
    fun `configured failure is thrown by seedIfUnseeded`() =
        runTest {
            val boom = IOException("storage unavailable")
            val fake = FakeEnabledModelsPort().apply { failure = boom }

            assertSame(
                boom,
                assertFailsWith<IOException> { fake.seedIfUnseeded(starterModelIds = setOf("openai/gpt-5")) },
            )
        }

    @Test
    fun `configured failure is thrown by clear`() =
        runTest {
            val boom = IOException("storage unavailable")
            val fake = FakeEnabledModelsPort().apply { failure = boom }

            assertSame(boom, assertFailsWith<IOException> { fake.clear() })
        }
}
