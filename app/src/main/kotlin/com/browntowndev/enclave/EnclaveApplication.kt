package com.browntowndev.enclave

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import com.browntowndev.enclave.app.telemetry.AutomaticErrorTrackingCoordinator
import com.browntowndev.enclave.app.telemetry.OtelSdkInitializer
import com.browntowndev.enclave.core.ui.error.GlobalErrorHandler
import com.browntowndev.enclave.core.ui.error.UncaughtExceptionBoundary
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.infrastructure.data.sync.TelemetryUploadScheduler
import com.browntowndev.enclave.core.docgen.RustDocGenSchemaProvider
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.application.port.cac.CacIdleSessionSchedulerPort
import com.browntowndev.enclave.application.port.auth.AuthManager
import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.domain.qualifier.ApplicationScope
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.sync.CloudSyncAuthListener
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class EnclaveApplication :
    Application(),
    Configuration.Provider,
    coil3.SingletonImageLoader.Factory {
    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var authManager: AuthManager

    @Inject
    lateinit var cloudSyncPort: CloudSyncPort

    @Inject
    lateinit var cryptoManager: CryptoManagerPort

    @Inject
    lateinit var observeEntitlementStateUseCase: ObserveEntitlementStateUseCase

    @Inject
    @ApplicationScope
    lateinit var applicationScope: CoroutineScope

    @Inject
    lateinit var imageLoader: ImageLoader

    @Inject
    lateinit var toolEnvelopeParserFacadeInstaller: ToolEnvelopeParserFacadeInstaller

    @Inject
    lateinit var otelSdkInitializer: OtelSdkInitializer

    @Inject
    lateinit var telemetryUploadScheduler: TelemetryUploadScheduler

    @Inject
    lateinit var cacIdleSessionScheduler: CacIdleSessionSchedulerPort

    @Inject
    lateinit var loggingPort: LoggingPort

    @Inject
    lateinit var automaticErrorTrackingCoordinator: AutomaticErrorTrackingCoordinator

    @Inject
    lateinit var viewModelErrorHandler: ViewModelErrorHandler

    override fun newImageLoader(context: android.content.Context): ImageLoader = imageLoader

    override fun onCreate() {
        super.onCreate()

        // ENC-311: last-resort exceptional boundary (canon section 11). Installed
        // first so failures during startup still record exactly once; chains to
        // the previously registered handler (Crashlytics fatal capture).
        UncaughtExceptionBoundary.install { tag, message, throwable ->
            loggingPort.recordExceptionalFailure(tag, message, throwable)
        }
        // ENC-275: route uncaught coroutine failures through the shell error
        // handler (records once, shows generic copy with Ref code). The sink
        // is shared across handler instances, so the ServiceLoader-created
        // GlobalErrorHandler receives it too.
        GlobalErrorHandler.attach(viewModelErrorHandler)
        otelSdkInitializer.initialize()
        telemetryUploadScheduler.schedule()
        cacIdleSessionScheduler.schedulePeriodicCheck()

        toolEnvelopeParserFacadeInstaller.install()
        ToolDefinition.schemaProvider = RustDocGenSchemaProvider()

        applicationScope.launch {
            combine(
                authManager.authState,
                cryptoManager.isVaultUnlocked,
                observeEntitlementStateUseCase(),
            ) { authState, isUnlocked, entitlementState ->
                Triple(authState, isUnlocked, entitlementState)
            }.collect { (authState, isUnlocked, entitlementState) ->
                CloudSyncAuthListener.onAuthAndVaultStateChanged(
                    authState = authState,
                    isVaultUnlocked = isUnlocked,
                    entitlementState = entitlementState,
                    cloudSyncPort = cloudSyncPort,
                )
            }
        }
    }

    override val workManagerConfiguration: Configuration
        get() =
            Configuration
                .Builder()
                .setWorkerFactory(workerFactory)
                .build()
}
