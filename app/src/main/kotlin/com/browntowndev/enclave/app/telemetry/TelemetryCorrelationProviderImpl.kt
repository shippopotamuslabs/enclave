package com.browntowndev.enclave.app.telemetry

import androidx.annotation.VisibleForTesting
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.BuildConfig
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationContext
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProviderPort
import com.browntowndev.enclave.core.infrastructure.data.telemetry.AutomaticErrorTrackingGateImpl
import com.browntowndev.enclave.domain.model.settings.SettingsPreferenceKeys
import com.browntowndev.enclave.application.qualifier.ApplicationScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

private val telemetryInstallIdKey = stringPreferencesKey(SettingsPreferenceKeys.TELEMETRY_INSTALL_ID)

/**
 * Production [TelemetryCorrelationProviderPort] (ENC-840), built on the same
 * settings DataStore + application-scope flow caching as
 * [AutomaticErrorTrackingGateImpl].
 *
 * - [TelemetryCorrelationContext.sessionId] is a UUID generated once per
 *   process (per launch).
 * - [TelemetryCorrelationContext.appVersion] is `BuildConfig.VERSION_NAME`.
 * - [TelemetryCorrelationContext.installIdHash] is the lowercase hex
 *   SHA-256 of `"$INSTALL_SALT:<install-scoped UUID>"`. The UUID is
 *   generated once and persisted in the settings DataStore; the raw value
 *   never leaves the device. The salt is a fixed app constant for v1 and
 *   may be rotated together with the install id — the pair rotates on
 *   reinstall (DataStore is cleared) and, once account-deletion clears
 *   the key, on account delete. Until the first DataStore emission lands
 *   the hash is empty rather than a fabricated value.
 */
@Singleton
class TelemetryCorrelationProviderImpl
    @VisibleForTesting
    internal constructor(
        dataStore: DataStore<Preferences>,
        @ApplicationScope applicationScope: CoroutineScope,
        private val sessionId: String,
        private val appVersion: String,
    ) : TelemetryCorrelationProviderPort {
        @Inject
        constructor(
            dataStore: DataStore<Preferences>,
            @ApplicationScope applicationScope: CoroutineScope,
        ) : this(
            dataStore = dataStore,
            applicationScope = applicationScope,
            sessionId = UUID.randomUUID().toString(),
            appVersion = BuildConfig.VERSION_NAME,
        )

        private val installId = MutableStateFlow<String?>(null)

        init {
            dataStore.data
                .map { preferences -> preferences[telemetryInstallIdKey] }
                .distinctUntilChanged()
                .onEach { stored ->
                    if (stored != null) {
                        installId.value = stored
                    } else {
                        // Null after a value was set means the key was cleared
                        // (e.g. account deletion): drop the stale id at once
                        // and generate a replacement. The edit transform only
                        // writes when the key is still absent, so a value that
                        // appeared in between is never clobbered; a failed
                        // write is caught here and retried on the next
                        // emission instead of escaping to the scope handler.
                        installId.value = null
                        applicationScope.launch {
                            try {
                                dataStore.edit { preferences ->
                                    if (preferences[telemetryInstallIdKey] == null) {
                                        preferences[telemetryInstallIdKey] = UUID.randomUUID().toString()
                                    }
                                }
                            } catch (error: CancellationException) {
                                throw error
                            } catch (_: Exception) {
                                // Retry happens on the next DataStore emission.
                            }
                        }
                    }
                }.launchIn(applicationScope)
        }

        override fun correlationContext(): TelemetryCorrelationContext =
            TelemetryCorrelationContext(
                sessionId = sessionId,
                installIdHash = installId.value?.let { hashInstallId(it) }.orEmpty(),
                appVersion = appVersion,
            )

        companion object {
            /** Fixed v1 salt for the install-id hash; rotatable with the install id. */
            const val INSTALL_SALT = "enclave-telemetry-install-v1"

            /** Full lowercase-hex SHA-256 of `"$INSTALL_SALT:$installId"`. */
            fun hashInstallId(installId: String): String =
                MessageDigest
                    .getInstance("SHA-256")
                    .digest("$INSTALL_SALT:$installId".toByteArray(StandardCharsets.UTF_8))
                    .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xFF) }
        }
    }
