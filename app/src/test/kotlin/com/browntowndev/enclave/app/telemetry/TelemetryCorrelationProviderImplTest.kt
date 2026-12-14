package com.browntowndev.enclave.app.telemetry

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.domain.model.settings.SettingsPreferenceKeys
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

@OptIn(ExperimentalCoroutinesApi::class)
class TelemetryCorrelationProviderImplTest {
    private class FakeDataStore(
        initial: Preferences = emptyPreferences(),
    ) : DataStore<Preferences> {
        private val state = MutableStateFlow(initial)

        /** When true, every edit fails like a DataStore IO error. */
        var failEdits = false

        /** When set, this value lands just before the next edit transform runs (lost-update race). */
        var racingValue: Preferences? = null

        override val data: Flow<Preferences> = state

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            if (failEdits) throw IOException("simulated DataStore write failure")
            racingValue?.let { state.value = it }
            racingValue = null
            val updated = transform(state.value)
            state.value = updated
            return updated
        }

        fun current(): Preferences = state.value

        suspend fun clear(key: Preferences.Key<String>) {
            updateData { prefs -> prefs.toMutablePreferences().apply { remove(key) } }
        }
    }

    private val installIdKey = stringPreferencesKey(SettingsPreferenceKeys.TELEMETRY_INSTALL_ID)

    private fun provider(
        dataStore: FakeDataStore,
        scope: TestScope,
        sessionId: String = "session-fixed",
        appVersion: String = "9.9.9-test",
    ): TelemetryCorrelationProviderImpl =
        TelemetryCorrelationProviderImpl(
            dataStore = dataStore,
            applicationScope = scope,
            sessionId = sessionId,
            appVersion = appVersion,
        )

    @Test
    fun `hashInstallId is full lowercase hex SHA-256 of salted install id`() {
        val installId = "11111111-2222-3333-4444-555555555555"
        val expected =
            MessageDigest
                .getInstance("SHA-256")
                .digest("enclave-telemetry-install-v1:$installId".toByteArray(StandardCharsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xFF) }

        val hash = TelemetryCorrelationProviderImpl.hashInstallId(installId)

        assertEquals(expected, hash)
        assertEquals(64, hash.length)
        assertTrue(hash.all { it in '0'..'9' || it in 'a'..'f' })
        assertNotEquals(hash, TelemetryCorrelationProviderImpl.hashInstallId("other-install-id"))
    }

    @Test
    fun `context returns injected session and version and stable session across calls`() {
        val scope = TestScope()
        val provider = provider(FakeDataStore(), scope)

        val first = provider.correlationContext()
        val second = provider.correlationContext()

        assertEquals("session-fixed", first.sessionId)
        assertEquals(first.sessionId, second.sessionId)
        assertEquals("9.9.9-test", first.appVersion)
    }

    @Test
    fun `install id is generated and persisted once and hashed into the context`() {
        val scope = TestScope()
        val dataStore = FakeDataStore()
        val provider = provider(dataStore, scope)

        scope.advanceUntilIdle()

        val storedId = dataStore.current()[installIdKey]
        assertTrue(!storedId.isNullOrBlank(), "expected a persisted install id")
        assertEquals(
            TelemetryCorrelationProviderImpl.hashInstallId(storedId!!),
            provider.correlationContext().installIdHash,
        )

        scope.advanceUntilIdle()
        assertEquals(storedId, dataStore.current()[installIdKey])
    }

    @Test
    fun `pre-existing install id is reused instead of regenerated`() {
        val scope = TestScope()
        val existingId = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"
        val dataStore = FakeDataStore(preferencesOf(installIdKey to existingId))
        val provider = provider(dataStore, scope)

        scope.advanceUntilIdle()

        assertEquals(existingId, dataStore.current()[installIdKey])
        assertEquals(
            TelemetryCorrelationProviderImpl.hashInstallId(existingId),
            provider.correlationContext().installIdHash,
        )
    }

    @Test
    fun `clearing the key rotates the install id on every clear`() =
        runTest {
            val scope = TestScope(testScheduler)
            val dataStore = FakeDataStore()
            val provider = provider(dataStore, scope)
            scope.advanceUntilIdle()

            val firstId = dataStore.current()[installIdKey]
            assertTrue(!firstId.isNullOrBlank(), "expected a persisted install id")

            dataStore.clear(installIdKey)
            scope.advanceUntilIdle()
            val secondId = dataStore.current()[installIdKey]
            assertTrue(!secondId.isNullOrBlank(), "expected a regenerated install id after clear")
            assertNotEquals(firstId, secondId)
            assertEquals(
                TelemetryCorrelationProviderImpl.hashInstallId(secondId!!),
                provider.correlationContext().installIdHash,
            )

            // A second clear in the same process must rotate again (no one-shot latch).
            dataStore.clear(installIdKey)
            scope.advanceUntilIdle()
            val thirdId = dataStore.current()[installIdKey]
            assertTrue(!thirdId.isNullOrBlank(), "expected a regenerated install id after second clear")
            assertNotEquals(secondId, thirdId)
        }

    @Test
    fun `generation edit does not clobber a value stored after the null emission`() =
        runTest {
            val scope = TestScope(testScheduler)
            val dataStore = FakeDataStore()
            val racedId = "raced-between-emission-and-edit"
            dataStore.racingValue = preferencesOf(installIdKey to racedId)
            val provider = provider(dataStore, scope)

            scope.advanceUntilIdle()

            assertEquals(racedId, dataStore.current()[installIdKey])
            assertEquals(
                TelemetryCorrelationProviderImpl.hashInstallId(racedId),
                provider.correlationContext().installIdHash,
            )
        }

    @Test
    fun `edit failure is recovered and a later clear regenerates the id`() =
        runTest {
            val scope = TestScope(testScheduler)
            val dataStore = FakeDataStore()
            dataStore.failEdits = true
            val provider = provider(dataStore, scope)

            // The failed edit must not escape into the application scope.
            scope.advanceUntilIdle()
            assertEquals("", provider.correlationContext().installIdHash)

            dataStore.failEdits = false
            dataStore.updateData { prefs ->
                prefs.toMutablePreferences().apply { this[installIdKey] = "recovered-id" }
            }
            scope.advanceUntilIdle()
            assertEquals(
                TelemetryCorrelationProviderImpl.hashInstallId("recovered-id"),
                provider.correlationContext().installIdHash,
            )

            dataStore.clear(installIdKey)
            scope.advanceUntilIdle()
            val regenerated = dataStore.current()[installIdKey]
            assertTrue(!regenerated.isNullOrBlank(), "expected regeneration after the recovered clear")
            assertNotEquals("recovered-id", regenerated)
        }
}
