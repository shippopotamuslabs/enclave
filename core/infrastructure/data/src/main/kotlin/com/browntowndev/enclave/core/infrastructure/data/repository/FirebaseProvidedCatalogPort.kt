package com.browntowndev.enclave.core.infrastructure.data.repository

import android.content.Context
import com.browntowndev.enclave.application.port.repository.ProvidedCatalogPort
import com.browntowndev.enclave.core.infrastructure.data.R
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ProvidedRosterSnapshot
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/** Remote Config parameter name shared with the server roster source (ENC-1042). */
internal const val PROVIDED_MODELS_RC_PARAM = "provided_models_json"

/**
 * Firebase Remote Config-backed [ProvidedCatalogPort] (ENC-1042).
 *
 * The bundled `remote_config_defaults.xml` in this module is the only
 * shipped roster copy and doubles as the Remote Config SDK defaults:
 * until the first successful fetch-and-activate, the snapshot serves
 * the parsed bundled defaults. A parse or fetch failure keeps the
 * prior values and never crashes the caller. JSON and bundled-XML
 * parsing live in `ProvidedRosterJsonParser.kt`.
 */
@Singleton
class FirebaseProvidedCatalogPort
    @Inject
    constructor(
        @ApplicationContext context: Context,
        private val remoteConfig: FirebaseRemoteConfig,
        private val loggingPort: LoggingPort,
    ) : ProvidedCatalogPort {
        private companion object {
            const val TAG = "ProvidedCatalog"
        }

        private val snapshotFlow = MutableStateFlow(ProvidedRosterSnapshot())
        override val snapshot: StateFlow<ProvidedRosterSnapshot> = snapshotFlow.asStateFlow()

        init {
            try {
                remoteConfig.setDefaultsAsync(R.xml.remote_config_defaults)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Defaults registration is best-effort; the direct XML
                // parse below still seeds the initial snapshot.
                Unit
            }
            parseBundledDefaults(context)?.let { snapshotFlow.value = it }
        }

        override suspend fun refresh() {
            try {
                remoteConfig.fetchAndActivate().await()
                parseProvidedModelsJson(remoteConfig.getString(PROVIDED_MODELS_RC_PARAM))
                    ?.let { snapshotFlow.value = it }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // Keep prior values on any fetch/parse failure.
                loggingPort.warning(TAG, "Provided roster refresh failed; keeping prior snapshot", error)
            }
        }

        private fun parseBundledDefaults(context: Context): ProvidedRosterSnapshot? =
            try {
                parseBundledDefaultsXml(context.resources.getXml(R.xml.remote_config_defaults))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
    }
