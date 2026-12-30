package com.browntowndev.enclave.core.infrastructure.data.repository

import app.cash.turbine.test
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertFailsWith

/** ENC-1158 contract tests for the real DataStore provided-media repository. */
class DataStoreProvidedMediaEnabledModelsRepositoryTest {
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
    fun `fresh store is unseeded and emits on toggle`() =
        runTest {
            val repo = DataStoreProvidedMediaEnabledModelsRepository(createStore(backgroundScope, "media"))

            assertEquals(ProvidedMediaEnabledModelsState(), repo.getState())
            repo.observeState().test {
                assertEquals(ProvidedMediaEnabledModelsState(), awaitItem())
                repo.setModelEnabled(
                    modelId = "fal-ai/flux/schnell",
                    enabled = false,
                    unseededBaselineIds = setOf("fal-ai/flux/schnell", "fal-ai/flux/dev"),
                )
                assertEquals(
                    ProvidedMediaEnabledModelsState(enabledModelIds = setOf("fal-ai/flux/dev"), isSeeded = true),
                    awaitItem(),
                )
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `clear returns store to unseeded`() =
        runTest {
            val repo = DataStoreProvidedMediaEnabledModelsRepository(createStore(backgroundScope, "media-clear"))
            repo.setModelEnabled(modelId = "fal-ai/flux/dev", enabled = true)
            assertTrue(repo.observeState().first().isSeeded)

            repo.clear()

            assertEquals(ProvidedMediaEnabledModelsState(), repo.getState())
        }

    @Test
    fun `blank model id is rejected without mutating state`() =
        runTest {
            val repo = DataStoreProvidedMediaEnabledModelsRepository(createStore(backgroundScope, "media-blank"))

            assertFailsWith<IllegalArgumentException> {
                repo.setModelEnabled(modelId = " ", enabled = true)
            }
            assertEquals(ProvidedMediaEnabledModelsState(), repo.getState())
        }

    @Test
    fun `disabled override persists while unseeded and clears cleanly`() =
        runTest {
            val repo = DataStoreProvidedMediaEnabledModelsRepository(createStore(backgroundScope, "media-override"))

            repo.setModelDisabledOverride(modelId = "fal-ai/flux/schnell", disabled = true)
            assertEquals(
                ProvidedMediaEnabledModelsState(
                    enabledModelIds = emptySet(),
                    isSeeded = false,
                    disabledModelIds = setOf("fal-ai/flux/schnell"),
                ),
                repo.getState(),
            )

            repo.setModelEnabled(
                modelId = "fal-ai/flux/dev",
                enabled = true,
                unseededBaselineIds = setOf("fal-ai/flux/dev"),
            )
            assertTrue(repo.getState().isSeeded)
            assertTrue(repo.getState().disabledModelIds.isEmpty())

            repo.clear()
            assertEquals(ProvidedMediaEnabledModelsState(), repo.getState())
        }
}
