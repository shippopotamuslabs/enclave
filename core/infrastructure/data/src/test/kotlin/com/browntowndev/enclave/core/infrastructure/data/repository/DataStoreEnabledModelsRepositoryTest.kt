package com.browntowndev.enclave.core.infrastructure.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.browntowndev.enclave.application.port.repository.EnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeEnabledModelsPort
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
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

            assertTrue(port.seedIfUnseeded(setOf(" openai/gpt-5 ", "google/gemini-3-flash-preview", " ")))
            assertEquals(
                EnabledModelsState(
                    enabledModelIds = setOf("openai/gpt-5", "google/gemini-3-flash-preview"),
                    isSeeded = true,
                ),
                port.getState(),
            )
        }

    @Test
    fun `seedIfUnseeded does not overwrite later edits`() =
        runTest {
            val port = createPort(backgroundScope, "seed-no-overwrite")
            port.seedIfUnseeded(setOf("openai/gpt-5"))

            assertFalse(port.seedIfUnseeded(setOf("anthropic/claude-sonnet-4.5")))
            assertEquals(
                EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true),
                port.getState(),
            )
        }

    @Test
    fun `seedIfUnseeded does not reseed empty seeded state`() =
        runTest {
            val port = createPort(backgroundScope, "seed-empty-seeded")
            port.seedIfUnseeded(setOf("openai/gpt-5"))
            port.setModelEnabled("openai/gpt-5", enabled = false)

            assertFalse(port.seedIfUnseeded(setOf("openai/gpt-5")))
            assertEquals(EnabledModelsState(enabledModelIds = emptySet(), isSeeded = true), port.getState())
        }

    @Test
    fun `seedIfUnseeded with empty or blank starter ids stays unseeded`() =
        runTest {
            val port = createPort(backgroundScope, "seed-blank")

            assertFalse(port.seedIfUnseeded(emptySet()))
            assertFalse(port.seedIfUnseeded(setOf("", "   ")))
            assertEquals(EnabledModelsState(enabledModelIds = emptySet(), isSeeded = false), port.getState())
        }

    @Test
    fun `setModelEnabled adds and removes id and marks seeded`() =
        runTest {
            val port = createPort(backgroundScope, "toggle")

            port.setModelEnabled("anthropic/claude-sonnet-4.5", enabled = true)
            assertEquals(
                EnabledModelsState(enabledModelIds = setOf("anthropic/claude-sonnet-4.5"), isSeeded = true),
                port.getState(),
            )

            port.setModelEnabled("anthropic/claude-sonnet-4.5", enabled = false)
            assertEquals(EnabledModelsState(enabledModelIds = emptySet(), isSeeded = true), port.getState())
        }

    @Test
    fun `setModelEnabled rejects blank or untrimmed id without mutating state`() =
        runTest {
            val port = createPort(backgroundScope, "toggle-invalid")

            assertFailsWith<IllegalArgumentException> {
                port.setModelEnabled("   ", enabled = true)
            }
            assertFailsWith<IllegalArgumentException> {
                port.setModelEnabled(" openai/gpt-5 ", enabled = true)
            }
            assertEquals(EnabledModelsState(enabledModelIds = emptySet(), isSeeded = false), port.getState())
        }

    @Test
    fun `clear resets ids and seeded marker`() =
        runTest {
            val port = createPort(backgroundScope, "clear")
            port.seedIfUnseeded(setOf("openai/gpt-5"))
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
    fun `existing id set key without seeded boolean is treated as seeded`() =
        runTest {
            val store = createStore(backgroundScope, "legacy-key")
            store.edit { it[stringSetPreferencesKey("enabled_provided_model_ids")] = setOf("openai/gpt-5") }
            val repo = DataStoreEnabledModelsRepository(store)

            assertEquals(
                EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true),
                repo.getState(),
            )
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
    fun `configured failure is thrown by port operations`() =
        runTest {
            val boom = IOException("storage unavailable")
            val fake = FakeEnabledModelsPort().apply { failure = boom }

            assertSame(boom, assertFailsWith<IOException> { fake.getState() })
            assertSame(boom, assertFailsWith<IOException> { fake.observeState().first() })
            assertSame(boom, assertFailsWith<IOException> { fake.setModelEnabled("openai/gpt-5", enabled = true) })
            assertSame(boom, assertFailsWith<IOException> { fake.seedIfUnseeded(setOf("openai/gpt-5")) })
            assertSame(boom, assertFailsWith<IOException> { fake.clear() })
        }
}
