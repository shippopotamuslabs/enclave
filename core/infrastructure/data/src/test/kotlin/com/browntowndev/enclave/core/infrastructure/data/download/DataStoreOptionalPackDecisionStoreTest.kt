package com.browntowndev.enclave.core.infrastructure.data.download

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.cash.turbine.test
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class DataStoreOptionalPackDecisionStoreTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `fresh store returns empty map and NOT_CHOSEN`() =
        runTest {
            val file = tempDir.resolve("decisions-${System.nanoTime()}.preferences_pb").toFile()
            val store = createStore(backgroundScope, file)

            assertTrue(store.getDecisions().isEmpty())
            assertEquals(OptionalPackDecision.NOT_CHOSEN, store.getDecision("sdxl-t2i"))
        }

    @Test
    fun `declined and chosen decisions persist across store instances`() =
        runTest {
            val file = tempDir.resolve("decisions-${System.nanoTime()}.preferences_pb").toFile()
            val firstJob = Job()
            val firstScope = CoroutineScope(Dispatchers.IO + firstJob)
            val store = createStore(firstScope, file)

            store.setDecision("sdxl-t2i", OptionalPackDecision.DECLINED)
            store.setDecision("juggernaut-xl-t2i", OptionalPackDecision.CHOSEN)
            firstJob.cancelAndJoin()

            val restartedStore = createStore(backgroundScope, file)
            assertEquals(OptionalPackDecision.DECLINED, restartedStore.getDecision("sdxl-t2i"))
            assertEquals(OptionalPackDecision.CHOSEN, restartedStore.getDecision("juggernaut-xl-t2i"))
            assertEquals(
                mapOf(
                    "sdxl-t2i" to OptionalPackDecision.DECLINED,
                    "juggernaut-xl-t2i" to OptionalPackDecision.CHOSEN,
                ),
                restartedStore.getDecisions(),
            )
        }

    @Test
    fun `setting NOT_CHOSEN removes stored decision and emits via observeDecisions`() =
        runTest {
            val file = tempDir.resolve("decisions-${System.nanoTime()}.preferences_pb").toFile()
            val store = createStore(backgroundScope, file)

            store.observeDecisions().test {
                assertEquals(emptyMap<String, OptionalPackDecision>(), awaitItem())

                store.setDecision("sd15-t2i", OptionalPackDecision.DECLINED)
                assertEquals(mapOf("sd15-t2i" to OptionalPackDecision.DECLINED), awaitItem())

                store.setDecision("sd15-t2i", OptionalPackDecision.NOT_CHOSEN)
                assertEquals(emptyMap<String, OptionalPackDecision>(), awaitItem())

                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `setDecisions writes every decision in one update`() =
        runTest {
            val file = tempDir.resolve("decisions-${System.nanoTime()}.preferences_pb").toFile()
            val store = createStore(backgroundScope, file)

            store.setDecisions(
                mapOf(
                    "sd15-t2i" to OptionalPackDecision.DECLINED,
                    "sdxl-t2i" to OptionalPackDecision.CHOSEN,
                ),
            )
            assertEquals(
                mapOf(
                    "sd15-t2i" to OptionalPackDecision.DECLINED,
                    "sdxl-t2i" to OptionalPackDecision.CHOSEN,
                ),
                store.getDecisions(),
            )

            store.setDecisions(
                mapOf(
                    "sd15-t2i" to OptionalPackDecision.NOT_CHOSEN,
                    "juggernaut-xl-t2i" to OptionalPackDecision.DECLINED,
                ),
            )
            assertEquals(
                mapOf(
                    "sdxl-t2i" to OptionalPackDecision.CHOSEN,
                    "juggernaut-xl-t2i" to OptionalPackDecision.DECLINED,
                ),
                store.getDecisions(),
            )
        }

    @Test
    fun `unknown wire value falls back safely to NOT_CHOSEN`() =
        runTest {
            val file = tempDir.resolve("decisions-${System.nanoTime()}.preferences_pb").toFile()
            val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope, produceFile = { file })
            dataStore.edit { prefs ->
                prefs[stringPreferencesKey("optional_pack_decision_sdxl-t2i")] = "corrupt_state"
            }

            val store = DataStoreOptionalPackDecisionStore(dataStore)
            assertEquals(OptionalPackDecision.NOT_CHOSEN, store.getDecision("sdxl-t2i"))
            assertTrue(store.getDecisions().isEmpty())
        }

    private fun createStore(
        scope: CoroutineScope,
        file: java.io.File,
    ): DataStoreOptionalPackDecisionStore =
        DataStoreOptionalPackDecisionStore(
            dataStore = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file }),
        )
}
