package com.browntowndev.enclave

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import com.browntowndev.enclave.app.telemetry.OtelSdkInitializer
import com.browntowndev.enclave.application.usecase.cac.ScheduleCacIdleSessionCheckUseCase
import com.browntowndev.enclave.application.usecase.content.ObserveUserContentEnrollUseCase
import com.browntowndev.enclave.application.usecase.content.RewriteLegacyCloudDataUseCase
import com.browntowndev.enclave.application.usecase.chat.ReconcileDeadTurnsUseCase
import com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase
import com.browntowndev.enclave.application.usecase.sync.ObserveCloudSyncGateUseCase
import com.browntowndev.enclave.application.usecase.telemetry.ObserveAutomaticErrorTrackingUseCase
import com.browntowndev.enclave.application.usecase.telemetry.ScheduleTelemetryUploadUseCase
import com.browntowndev.enclave.core.crashboundary.BoundarySite
import com.browntowndev.enclave.core.crashboundary.CrashBoundary
import com.browntowndev.enclave.core.crashboundary.UnexpectedFailure
import com.browntowndev.enclave.core.infrastructure.inference.utilityonnx.UtilityOnnxProcessService
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.core.ui.error.GlobalErrorHandler
import com.browntowndev.enclave.core.ui.error.UncaughtExceptionBoundary
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.inference.DynamicToolSchemaProvider
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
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
    // ENC-943 (TooManyFunctions, 15 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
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

        fun observeUserContentEnrollUseCase(): ObserveUserContentEnrollUseCase

        fun rewriteLegacyCloudDataUseCase(): RewriteLegacyCloudDataUseCase

        @ApplicationScope
        fun applicationScope(): CoroutineScope

        fun imageLoader(): ImageLoader

        fun toolEnvelopeParserFacadeInstaller(): ToolEnvelopeParserFacadeInstaller

        fun dynamicToolSchemaProvider(): DynamicToolSchemaProvider

        fun otelSdkInitializer(): OtelSdkInitializer

        fun crashBoundary(): CrashBoundary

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
        val crashBoundary = entryPoint.crashBoundary()
        val applicationScope = entryPoint.applicationScope()
        val scheduleTelemetryUploadUseCase = entryPoint.scheduleTelemetryUploadUseCase()
        // ENC-786: resolving the provider forces its construction (and thus
        // ToolDefinition.schemaProvider registration in DocGenModule) at the
        // same point in startup ordering the field injection occupied.
        entryPoint.dynamicToolSchemaProvider()

        // ENC-311 / ENC-1288: last-resort unexpected-failure boundary. Installed
        // first so failures during startup still record exactly once; chains to
        // the previously registered handler (Crashlytics fatal capture).
        UncaughtExceptionBoundary.install { tag, message, throwable ->
            DebugLog.e(tag, message, throwable)
            crashBoundary.recordUnexpected(
                UnexpectedFailure(
                    site = BoundarySite.GLOBAL_HANDLER,
                    operation = OperationName("app.uncaught_exception"),
                    reason = OperationErrorType.UNEXPECTED_FAILURE,
                    throwable = throwable,
                ),
            )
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
        // ENC-1386: idempotent startup enroll after sign-in; fail-open inside the use case.
        entryPoint.observeUserContentEnrollUseCase().start(applicationScope)
        // ENC-1389: startup rewrite of legacy device-key cloud data to the
        // server-envelope forms; sibling seam to enroll, fail-open inside.
        entryPoint.rewriteLegacyCloudDataUseCase().start(applicationScope)

        // ENC-1194 slice E: persist terminal state for dead turns found
        // at startup. Registry emptiness decides; a failure is logged
        // and startup continues, and the next launch (or chat open)
        // retries the reconciliation.
        launchDeadTurnReconciliation(
            reconcileDeadTurnsUseCase = entryPoint.reconcileDeadTurnsUseCase(),
            scope = applicationScope,
        )
    }

    private fun launchDeadTurnReconciliation(
        reconcileDeadTurnsUseCase: ReconcileDeadTurnsUseCase,
        scope: CoroutineScope,
    ) {
        scope.launch {
            // ENC-1255: a thrown invoke publishes its partial outcome for
            // drainOutcome. Drain and log it on both failure paths below
            // without masking the original failure; the generic warnings
            // stay exactly as before.
            fun logDrainedSteerFailures() {
                reconcileDeadTurnsUseCase.drainOutcome().steerHandoffFailures.forEach { failure ->
                    DebugLog.w(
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
                            DebugLog.w(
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
                        DebugLog.w(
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
