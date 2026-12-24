package com.browntowndev.enclave.core.infrastructure.data.repository

import app.cash.turbine.test
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertFailsWith

/** ENC-1045 contract tests for the real DataStore BYOK/local repositories. */
class DataStoreByokLocalEnabledModelsRepositoryTest {
    @TempDir
    lateinit var tempDir: Path

    private fun createStore(
        scope: CoroutineScope,
        name: String,
    ) = PreferenceDataStoreFactory.create(
        scope = scope,
        produceFile = { tempDir.resolve("$name.preferences_pb").toFile() },
    )

    @Test
    fun `byok fresh store is unseeded and emits on toggle`() =
        runTest {
            val repo = DataStoreByokEnabledModelsRepository(createStore(backgroundScope, "byok"))

            assertEquals(ByokEnabledModelsState(), repo.getState())
            repo.observeState().test {
                assertEquals(ByokEnabledModelsState(), awaitItem())
                repo.setModelEnabled(
                    configId = "cfg-or-1",
                    enabled = false,
                    unseededBaselineIds = setOf("cfg-or-1", "cfg-or-2"),
                )
                assertEquals(
                    ByokEnabledModelsState(enabledConfigIds = setOf("cfg-or-2"), isSeeded = true),
                    awaitItem(),
                )
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `byok clear returns store to unseeded`() =
        runTest {
            val repo = DataStoreByokEnabledModelsRepository(createStore(backgroundScope, "byok-clear"))
            repo.setModelEnabled(configId = "cfg-or-1", enabled = true)
            assertTrue(repo.observeState().first().isSeeded)

            repo.clear()

            assertEquals(ByokEnabledModelsState(), repo.getState())
        }

    @Test
    fun `byok blank config id is rejected without mutating state`() =
        runTest {
            val repo = DataStoreByokEnabledModelsRepository(createStore(backgroundScope, "byok-blank"))

            assertFailsWith<IllegalArgumentException> {
                repo.setModelEnabled(configId = "  ", enabled = true)
            }
            assertEquals(ByokEnabledModelsState(), repo.getState())
        }

    @Test
    fun `byok observe suppresses unrelated preference writes`() =
        runTest {
            val store = createStore(backgroundScope, "byok-emissions")
            val repo = DataStoreByokEnabledModelsRepository(store)

            repo.observeState().test {
                assertEquals(ByokEnabledModelsState(), awaitItem())
                repo.setModelEnabled(configId = "cfg-or-1", enabled = true)
                assertEquals(
                    ByokEnabledModelsState(enabledConfigIds = setOf("cfg-or-1"), isSeeded = true),
                    awaitItem(),
                )
                store.edit { prefs -> prefs[booleanPreferencesKey("unrelated_marker")] = true }
                repo.setModelEnabled(configId = "cfg-or-2", enabled = true)
                assertEquals(
                    ByokEnabledModelsState(enabledConfigIds = setOf("cfg-or-1", "cfg-or-2"), isSeeded = true),
                    awaitItem(),
                )
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `local fresh store is unseeded and enable seeds with baseline`() =
        runTest {
            val repo = DataStoreLocalEnabledModelsRepository(createStore(backgroundScope, "local"))

            assertEquals(LocalEnabledModelsState(), repo.getState())
            repo.setModelEnabled(
                configId = "loc-1",
                enabled = true,
                unseededBaselineIds = setOf("loc-2"),
            )
            assertEquals(
                LocalEnabledModelsState(enabledConfigIds = setOf("loc-1", "loc-2"), isSeeded = true),
                repo.getState(),
            )
        }

    @Test
    fun `local clear returns store to unseeded and blank id is rejected`() =
        runTest {
            val repo = DataStoreLocalEnabledModelsRepository(createStore(backgroundScope, "local-clear"))
            repo.setModelEnabled(configId = "loc-1", enabled = true)

            assertFailsWith<IllegalArgumentException> {
                repo.setModelEnabled(configId = " loc-1 ", enabled = false)
            }
            repo.clear()

            assertEquals(LocalEnabledModelsState(), repo.getState())
        }
}
