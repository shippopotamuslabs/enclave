package com.browntowndev.enclave.core.infrastructure.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.browntowndev.enclave.domain.model.config.OpenRouterDataCollectionPolicy
import com.browntowndev.enclave.domain.model.config.OpenRouterProviderSort
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class DataStoreProvidedModelRoutingRepositoryTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `fresh store snapshot is empty`() =
        runTest {
            val repo = createRepo(backgroundScope, "fresh")

            assertEquals(emptyMap<String, OpenRouterRoutingConfiguration>(), repo.snapshot.first())
        }

    @Test
    fun `setForModel roundtrips a pinned configuration into the snapshot`() =
        runTest {
            val repo = createRepo(backgroundScope, "roundtrip")
            val config =
                OpenRouterRoutingConfiguration(
                    providerSort = OpenRouterProviderSort.PRICE,
                    allowFallbacks = false,
                    requireParameters = true,
                    dataCollectionPolicy = OpenRouterDataCollectionPolicy.ALLOW,
                    zeroDataRetention = true,
                    preferredProvider = "amazon-bedrock/eu-west-1",
                )

            repo.setForModel("anthropic/claude-sonnet-4.5", config)

            assertEquals(mapOf("anthropic/claude-sonnet-4.5" to config), repo.snapshot.first())
        }

    @Test
    fun `setForModel persists across repository instances over the same store`() =
        runTest {
            val store =
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { tempDir.resolve("persisted.preferences_pb").toFile() },
                )
            val config =
                OpenRouterRoutingConfiguration(
                    providerSort = OpenRouterProviderSort.LATENCY,
                    allowFallbacks = true,
                    requireParameters = false,
                    dataCollectionPolicy = OpenRouterDataCollectionPolicy.DENY,
                    zeroDataRetention = false,
                    preferredProvider = null,
                )
            DataStoreProvidedModelRoutingRepository(store, backgroundScope)
                .setForModel("openai/gpt-5", config)

            val reopened = DataStoreProvidedModelRoutingRepository(store, backgroundScope)

            assertEquals(
                mapOf("openai/gpt-5" to config),
                reopened.snapshot.first { it == mapOf("openai/gpt-5" to config) },
            )
        }

    @Test
    fun `setForModel replaces only the targeted model and blank ids are ignored`() =
        runTest {
            val repo = createRepo(backgroundScope, "replace")
            val first = OpenRouterRoutingConfiguration(preferredProvider = "anthropic")
            val second =
                OpenRouterRoutingConfiguration(
                    providerSort = OpenRouterProviderSort.THROUGHPUT,
                    preferredProvider = "openai",
                )

            repo.setForModel("anthropic/claude-sonnet-4.5", first)
            repo.setForModel("openai/gpt-5", second)
            repo.setForModel("   ", OpenRouterRoutingConfiguration())
            val replacement = OpenRouterRoutingConfiguration(preferredProvider = "google-vertex/global")
            repo.setForModel("anthropic/claude-sonnet-4.5", replacement)

            assertEquals(
                mapOf("anthropic/claude-sonnet-4.5" to replacement, "openai/gpt-5" to second),
                repo.snapshot.first(),
            )
        }

    @Test
    fun `clear empties the snapshot`() =
        runTest {
            val repo = createRepo(backgroundScope, "clear")
            repo.setForModel("openai/gpt-5", OpenRouterRoutingConfiguration())

            repo.clear()

            assertEquals(emptyMap<String, OpenRouterRoutingConfiguration>(), repo.snapshot.first())
        }

    private fun createRepo(
        scope: CoroutineScope,
        name: String,
    ): DataStoreProvidedModelRoutingRepository =
        DataStoreProvidedModelRoutingRepository(
            PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { tempDir.resolve("$name.preferences_pb").toFile() },
            ),
            scope,
        )
}
