package com.browntowndev.enclave

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import com.browntowndev.enclave.app.telemetry.AutomaticErrorTrackingCoordinator
import com.browntowndev.enclave.app.telemetry.OtelSdkInitializer
import com.browntowndev.enclave.application.usecase.cac.ScheduleCacIdleSessionCheckUseCase
import com.browntowndev.enclave.application.usecase.sync.ObserveCloudSyncGateUseCase
import com.browntowndev.enclave.application.usecase.telemetry.ScheduleTelemetryUploadUseCase
import com.browntowndev.enclave.core.docgen.ToolDefinitionSchemaProviderInitializer
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.ui.error.GlobalErrorHandler
import com.browntowndev.enclave.core.ui.error.UncaughtExceptionBoundary
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.qualifier.ApplicationScope
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import javax.inject.Inject

@HiltAndroidApp
class EnclaveApplication :
    Application(),
    Configuration.Provider,
    coil3.SingletonImageLoader.Factory {
    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var scheduleTelemetryUploadUseCase: ScheduleTelemetryUploadUseCase

    @Inject
    lateinit var scheduleCacIdleSessionCheckUseCase: ScheduleCacIdleSessionCheckUseCase

    @Inject
    lateinit var observeCloudSyncGateUseCase: ObserveCloudSyncGateUseCase

    @Inject
    @ApplicationScope
    lateinit var applicationScope: CoroutineScope

    @Inject
    lateinit var imageLoader: ImageLoader

    @Inject
    lateinit var toolEnvelopeParserFacadeInstaller: ToolEnvelopeParserFacadeInstaller

    @Inject
    lateinit var toolDefinitionSchemaProviderInitializer: ToolDefinitionSchemaProviderInitializer

    @Inject
    lateinit var otelSdkInitializer: OtelSdkInitializer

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
        scheduleTelemetryUploadUseCase()
        scheduleCacIdleSessionCheckUseCase()

        toolEnvelopeParserFacadeInstaller.install()
        toolDefinitionSchemaProviderInitializer.install()

        observeCloudSyncGateUseCase.start(applicationScope)
    }

    override val workManagerConfiguration: Configuration
        get() =
            Configuration
                .Builder()
                .setWorkerFactory(workerFactory)
                .build()
}
