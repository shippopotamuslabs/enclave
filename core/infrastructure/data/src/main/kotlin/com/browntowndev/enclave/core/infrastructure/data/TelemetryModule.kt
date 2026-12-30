package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGatePort
import com.browntowndev.enclave.application.port.telemetry.DecisionTracingVerbosePort
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProviderPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryUploadPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryUploadSchedulerPort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseAuthIdTokenProvider
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenCache
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.OtelTelemetryEmitter
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.OtelTelemetrySpanRecorder
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.TelemetryOtelEmitter
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.TelemetryOtlpClient
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.TelemetryOtlpClientImpl
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.TelemetryUploadAdapter
import com.browntowndev.enclave.core.infrastructure.data.sync.TelemetryUploadScheduler
import com.browntowndev.enclave.core.infrastructure.data.telemetry.AutomaticErrorTrackingGateImpl
import com.browntowndev.enclave.core.infrastructure.data.telemetry.FirebaseDecisionTracingVerbosePort
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetryImpl
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetrySpanRecorder
import com.google.firebase.auth.FirebaseAuth
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Telemetry bindings (ENC-786): extracted from [DataModule] so the consent
 * gate, upload scheduling, and the OTLP upload chain live in one cohesive
 * module. Pure DI reorganization; the bindings themselves are unchanged.
 */
@Module
@InstallIn(SingletonComponent::class)
object TelemetryModule {
    @Provides
    @Singleton
    fun provideFirebaseIdTokenProvider(firebaseAuth: FirebaseAuth): FirebaseIdTokenProvider = FirebaseAuthIdTokenProvider(firebaseAuth)

    @Provides
    @Singleton
    fun provideFirebaseIdTokenCache(
        firebaseAuth: FirebaseAuth,
        idTokenProvider: FirebaseIdTokenProvider,
    ): FirebaseIdTokenCache = FirebaseIdTokenCache(idTokenProvider).also { it.start(firebaseAuth) }

    @Provides
    @Singleton
    fun provideTelemetryOtelEmitter(
        tokenCache: FirebaseIdTokenCache,
        correlationProvider: TelemetryCorrelationProviderPort,
    ): TelemetryOtelEmitter = OtelTelemetryEmitter(tokenCache, correlationProvider)

    @Provides
    @Singleton
    fun provideTelemetryOtlpClient(emitter: TelemetryOtelEmitter): TelemetryOtlpClient = TelemetryOtlpClientImpl(emitter)

    @Provides
    @Singleton
    fun provideTelemetryUploadPort(adapter: TelemetryUploadAdapter): TelemetryUploadPort = adapter

    @Provides
    @Singleton
    fun provideTelemetrySpanRecorder(): TelemetrySpanRecorder = OtelTelemetrySpanRecorder()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class TelemetryBindingModule {
    @Binds
    @Singleton
    abstract fun bindAutomaticErrorTrackingGate(impl: AutomaticErrorTrackingGateImpl): AutomaticErrorTrackingGatePort

    @Binds
    @Singleton
    abstract fun bindTelemetryUploadSchedulerPort(impl: TelemetryUploadScheduler): TelemetryUploadSchedulerPort

    @Binds
    @Singleton
    abstract fun bindTelemetry(impl: TelemetryImpl): Telemetry

    @Binds
    @Singleton
    abstract fun bindDecisionTracingVerbosePort(impl: FirebaseDecisionTracingVerbosePort): DecisionTracingVerbosePort
}
