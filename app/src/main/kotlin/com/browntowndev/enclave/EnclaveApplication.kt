package com.browntowndev.enclave

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import com.browntowndev.enclave.app.telemetry.OtelSdkInitializer
import com.browntowndev.enclave.application.usecase.cac.ScheduleCacIdleSessionCheckUseCase
import com.browntowndev.enclave.application.usecase.chat.ReconcileDeadTurnsUseCase
import com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase
import com.browntowndev.enclave.application.usecase.settings.LegacyThinkingSlotMigrationOutcome
import com.browntowndev.enclave.application.usecase.settings.MigrateLegacyThinkingSlotUseCase
import com.browntowndev.enclave.application.usecase.sync.ObserveCloudSyncGateUseCase
import com.browntowndev.enclave.application.usecase.telemetry.ObserveAutomaticErrorTrackingUseCase
import com.browntowndev.enclave.application.usecase.telemetry.ScheduleTelemetryUploadUseCase
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.UtilityOnnxProcessService
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.ui.error.GlobalErrorHandler
import com.browntowndev.enclave.core.ui.error.UncaughtExceptionBoundary
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.inference.DynamicToolSchemaProvider
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.browntowndev.enclave.application.qualifier.ApplicationScope
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal fun isIsolatedUtilityOnnxProcess(processName: String?): Boolean =
    processName?.endsWith(UtilityOnnxProcessService.PROCESS_SUFFIX) == true

@HiltAndroidApp
class EnclaveApplication :
    Application(),
    Configuration.Provider,
    coil3.SingletonImageLoader.Factory {
    // ENC-943 (TooManyFunctions, 14 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
    @Suppress("TooManyFunctions")
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface MainProcessEntryPoint {
        fun workerFactory(): HiltWorkerFactory

        fun scheduleTelemetryUploadUseCase(): ScheduleTelemetryUploadUseCase

        fun scheduleCacIdleSessionCheckUseCase(): ScheduleCacIdleSessionCheckUseCase

        fun reconcileDeadTurnsUseCase(): ReconcileDeadTurnsUseCase

        fun observeCloudSyncGateUseCase(): ObserveCloudSyncGateUseCase

        fun observeProvidedRosterUseCase(): ObserveProvidedRosterUseCase

        fun migrateLegacyThinkingSlotUseCase(): MigrateLegacyThinkingSlotUseCase

        @ApplicationScope
        fun applicationScope(): CoroutineScope

        fun imageLoader(): ImageLoader

        fun toolEnvelopeParserFacadeInstaller(): ToolEnvelopeParserFacadeInstaller

        fun dynamicToolSchemaProvider(): DynamicToolSchemaProvider

        fun otelSdkInitializer(): OtelSdkInitializer

        fun loggingPort(): LoggingPort

        fun observeAutomaticErrorTrackingUseCase(): ObserveAutomaticErrorTrackingUseCase

        fun viewModelErrorHandler(): ViewModelErrorHandler
    }

    // Lazily resolved so the isolated :utility_onnx worker process never triggers
    // Hilt injection of DataStore, Room, WorkManager, Coil, or OTel (ENC-870).
    private val mainProcessEntryPoint: MainProcessEntryPoint by lazy {
        EntryPointAccessors.fromApplication(this, MainProcessEntryPoint::class.java)
    }

    override fun newImageLoader(context: android.content.Context): ImageLoader =
        resolveImageLoader(context = context, processName = getProcessName())

    internal fun resolveImageLoader(
        context: android.content.Context,
        processName: String?,
        mainLoaderProvider: () -> ImageLoader = { mainProcessEntryPoint.imageLoader() },
    ): ImageLoader =
        if (isIsolatedUtilityOnnxProcess(processName)) {
            ImageLoader.Builder(context).build()
        } else {
            mainLoaderProvider()
        }

    override fun onCreate() {
        super.onCreate()
        if (isIsolatedUtilityOnnxProcess(getProcessName())) return

        val entryPoint = mainProcessEntryPoint
        val loggingPort = entryPoint.loggingPort()
        val applicationScope = entryPoint.applicationScope()
        val scheduleTelemetryUploadUseCase = entryPoint.scheduleTelemetryUploadUseCase()
        // ENC-786: resolving the provider forces its construction (and thus
        // ToolDefinition.schemaProvider registration in DocGenModule) at the
        // same point in startup ordering the field injection occupied.
        entryPoint.dynamicToolSchemaProvider()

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
        GlobalErrorHandler.attach(entryPoint.viewModelErrorHandler())
        entryPoint.otelSdkInitializer().initialize()
        scheduleTelemetryUploadUseCase()
        entryPoint.scheduleCacIdleSessionCheckUseCase()()

        entryPoint.toolEnvelopeParserFacadeInstaller().install()

        entryPoint.observeAutomaticErrorTrackingUseCase().start(applicationScope)
        entryPoint.observeCloudSyncGateUseCase().start(applicationScope)
        // ENC-1042: one startup-class Remote Config refresh; the bundled
        // defaults already seed the snapshot, so this never blocks first
        // frame and no screen or turn refetches.
        entryPoint.observeProvidedRosterUseCase().start(applicationScope)

        // ENC-659: one-time idempotent capture of any legacy THINKING
        // assignment into its enabled-models set, then delete the row.
        // Contained like neighboring startup init: a failure is logged and
        // startup continues; the row stays in place so the next launch
        // retries the capture.
        applicationScope.launch {
            suspendRunCatching { entryPoint.migrateLegacyThinkingSlotUseCase()() }
                .onSuccess { outcome ->
                    if (outcome == LegacyThinkingSlotMigrationOutcome.NoTargetLeftInPlace) {
                        loggingPort.warning(
                            "EnclaveApplication",
                            "Legacy THINKING slot migration left the row in place; will retry next launch",
                        )
                    }
                }
                .onFailure { throwable ->
                    loggingPort.warning(
                        "EnclaveApplication",
                        "Legacy THINKING slot migration failed; will retry next launch: ${throwable.message}",
                    )
                }
        }

        // ENC-1194 slice E: persist terminal state for dead turns found
        // at startup. Registry emptiness decides; a failure is logged
        // and startup continues, and the next launch (or chat open)
        // retries the reconciliation.
        launchDeadTurnReconciliation(
            reconcileDeadTurnsUseCase = entryPoint.reconcileDeadTurnsUseCase(),
            loggingPort = loggingPort,
            scope = applicationScope,
        )
    }

    private fun launchDeadTurnReconciliation(
        reconcileDeadTurnsUseCase: ReconcileDeadTurnsUseCase,
        loggingPort: LoggingPort,
        scope: CoroutineScope,
    ) {
        scope.launch {
            // ENC-1255: a thrown invoke publishes its partial outcome for
            // drainOutcome. Drain and log it on both failure paths below
            // without masking the original failure; the generic warnings
            // stay exactly as before.
            fun logDrainedSteerFailures() {
                reconcileDeadTurnsUseCase.drainOutcome().steerHandoffFailures.forEach { failure ->
                    loggingPort.warning(
                        "EnclaveApplication",
                        "Dead-turn reconciliation could not degrade steer " +
                            "${failure.steerId?.value}; will retry next launch: " +
                            "${failure.cause.message}",
                        failure.cause,
                    )
                }
            }
            try {
                suspendRunCatching { reconcileDeadTurnsUseCase() }
                    .onSuccess { result ->
                        result.steerHandoffFailures.forEach { failure ->
                            loggingPort.warning(
                                "EnclaveApplication",
                                "Dead-turn reconciliation could not degrade steer " +
                                    "${failure.steerId?.value}; will retry next launch: " +
                                    "${failure.cause.message}",
                                failure.cause,
                            )
                        }
                    }
                    .onFailure { throwable ->
                        logDrainedSteerFailures()
                        loggingPort.warning(
                            "EnclaveApplication",
                            "Dead-turn reconciliation failed; will retry next launch: ${throwable.message}",
                        )
                    }
            } catch (e: CancellationException) {
                // suspendRunCatching rethrows cancellation; drainOutcome is
                // non-suspending, so it still runs in this cancelled
                // coroutine. Rethrow the same exception unchanged.
                logDrainedSteerFailures()
                throw e
            }
        }
    }

    override val workManagerConfiguration: Configuration
        get() = resolveWorkManagerConfiguration(processName = getProcessName())

    internal fun resolveWorkManagerConfiguration(
        processName: String?,
        mainWorkerFactoryProvider: () -> HiltWorkerFactory = { mainProcessEntryPoint.workerFactory() },
    ): Configuration =
        if (isIsolatedUtilityOnnxProcess(processName)) {
            Configuration.Builder().build()
        } else {
            Configuration
                .Builder()
                .setWorkerFactory(mainWorkerFactoryProvider())
                .build()
        }
}
