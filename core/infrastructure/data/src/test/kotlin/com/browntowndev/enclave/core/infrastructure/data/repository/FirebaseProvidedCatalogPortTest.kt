package com.browntowndev.enclave.core.infrastructure.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * ENC-1042 R4: [FirebaseProvidedCatalogPort] lifecycle over the
 * [ProvidedModelsRemoteConfig] seam. `FirebaseRemoteConfig` itself
 * cannot be faked (package-private constructor) and a real instance
 * needs FirebaseApp/network state, so the port depends on the seam
 * interface; the production adapter delegates to the SDK. Robolectric
 * supplies a real Context so the bundled-defaults XML parse in init
 * runs the production path.
 */
@ExtendWith(RobolectricExtension::class)
class FirebaseProvidedCatalogPortTest {
    private class FakeProvidedModelsRemoteConfig :
        ProvidedModelsRemoteConfig {
        var defaultsError: Throwable? = null
        var fetchError: Throwable? = null
        var fetchedJson: String? = null
        var fetchCalls: Int = 0

        override fun setDefaults() {
            defaultsError?.let { throw it }
        }

        override suspend fun fetchActivatedJson(): String? {
            fetchCalls += 1
            fetchError?.let { throw it }
            return fetchedJson
        }
    }

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun fetchedJson(): String =
        """{"roster":[{"modelId":"acme/from-remote","upstreamId":"acme/from-remote","displayName":"Acme: From Remote","enabled":true,"contextLength":128000,"maxOutputTokens":8192,"capabilities":{"vision":false,"reasoning":false,"tools":true},"pricing":{"promptUsdPerMillion":0.5,"completionUsdPerMillion":2.0}}],"defaultEnabledIds":["acme/from-remote"]}"""

    @Test
    fun `init seeds the bundled snapshot`() {
        val port = FirebaseProvidedCatalogPort(context, FakeProvidedModelsRemoteConfig())

        val snapshot = port.snapshot.value
        assertEquals(6, snapshot.roster.size)
        assertEquals("google/gemini-3-flash-preview", snapshot.roster.first().modelId)
        assertTrue(snapshot.defaultEnabledModelIds.contains("google/gemini-3-flash-preview"))
    }

    @Test
    fun `refresh success applies the fetched roster`() =
        runTest {
            withRecordingDebugLog { logging ->
                val remoteConfig = FakeProvidedModelsRemoteConfig().apply { fetchedJson = fetchedJson() }
                val port = FirebaseProvidedCatalogPort(context, remoteConfig)

                port.refresh()

                assertEquals(listOf("acme/from-remote"), port.snapshot.value.roster.map { it.modelId })
                assertEquals(setOf("acme/from-remote"), port.snapshot.value.defaultEnabledModelIds)
                assertTrue(logging.warningCalls.isEmpty())
                assertTrue(logging.warningWithThrowableCalls.isEmpty())
            }
        }

    @Test
    fun `refresh fetch failure logs a warning and keeps the snapshot`() =
        runTest {
            withRecordingDebugLog { logging ->
                val remoteConfig =
                    FakeProvidedModelsRemoteConfig().apply { fetchError = RuntimeException("rc down") }
                val port = FirebaseProvidedCatalogPort(context, remoteConfig)
                val before = port.snapshot.value

                port.refresh()

                assertEquals(before, port.snapshot.value)
                assertEquals(1, logging.warningWithThrowableCalls.size)
            }
        }

    @Test
    fun `refresh malformed JSON logs a warning and keeps the snapshot`() =
        runTest {
            withRecordingDebugLog { logging ->
                val remoteConfig = FakeProvidedModelsRemoteConfig().apply { fetchedJson = "{broken" }
                val port = FirebaseProvidedCatalogPort(context, remoteConfig)
                val before = port.snapshot.value

                port.refresh()

                assertEquals(before, port.snapshot.value)
                assertEquals(1, remoteConfig.fetchCalls)
                assertTrue(
                    logging.warningCalls.any { it.second.contains("malformed") },
                    "expected a malformed-roster warning, got ${logging.warningCalls}",
                )
            }
        }

    @Test
    fun `setDefaults failure still seeds the bundled snapshot`() {
        val remoteConfig =
            FakeProvidedModelsRemoteConfig().apply { defaultsError = RuntimeException("no defaults") }

        val port = FirebaseProvidedCatalogPort(context, remoteConfig)

        assertEquals(6, port.snapshot.value.roster.size)
        assertEquals("google/gemini-3-flash-preview", port.snapshot.value.roster.first().modelId)
    }
}
