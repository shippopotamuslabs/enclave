package com.browntowndev.enclave.app

import android.app.NotificationManager
import android.content.Context
import com.browntowndev.enclave.BuildConfig
import com.browntowndev.enclave.R
import com.browntowndev.enclave.app.telemetry.CrashBoundaryImpl
import com.browntowndev.enclave.app.telemetry.TelemetryCorrelationProviderImpl
import com.browntowndev.enclave.app.telemetry.TelemetryLoggingAdapter
import com.browntowndev.enclave.core.crashboundary.CrashBoundary
import com.browntowndev.enclave.core.infrastructure.data.FirebaseAvailability
import com.browntowndev.enclave.core.infrastructure.data.repository.TelemetryEventRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetryRouter
import com.browntowndev.enclave.core.infrastructure.data.sync.TelemetryUploadConfig
import com.browntowndev.enclave.domain.model.telemetry.TelemetryClientBuild
import com.browntowndev.enclave.core.logging.LocalLoggingPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.telemetry.CrashCollectionConsentPort
import com.browntowndev.enclave.application.port.telemetry.ExceptionalFailurePort
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProviderPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.core.logging.InternalTelemetryLogging
import com.browntowndev.enclave.core.infrastructure.inference.AndroidLoggingAdapter
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.TELEMETRY_SCHEMA_VERSION
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun provideTelemetryClientBuild(): TelemetryClientBuild =
        TelemetryClientBuild(
            appVersionName = BuildConfig.VERSION_NAME,
            appVersionCode = BuildConfig.VERSION_CODE.toLong(),
            telemetrySchemaVersion = TELEMETRY_SCHEMA_VERSION,
        )

    @Provides
    @Singleton
    fun provideNotificationManager(
        @ApplicationContext context: Context,
    ): NotificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    @Provides
    @Singleton
    fun provideTelemetryUploadConfig(
        @ApplicationContext context: Context,
    ): TelemetryUploadConfig = TelemetryUploadConfig(enabled = FirebaseAvailability.isConfigBacked(context))
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AppBindingModule {
    @Binds
    @Singleton
    abstract fun bindLoggingPort(telemetryLoggingAdapter: TelemetryLoggingAdapter): LoggingPort

    @Binds
    @Singleton
    @InternalTelemetryLogging
    abstract fun bindInternalTelemetryLoggingPort(androidLoggingAdapter: AndroidLoggingAdapter): LocalLoggingPort

    @Binds
    @Singleton
    abstract fun bindTelemetryEventPort(impl: TelemetryEventRepositoryImpl): TelemetryEventPort

    @Binds
    @Singleton
    abstract fun bindTelemetryCorrelationProvider(impl: TelemetryCorrelationProviderImpl): TelemetryCorrelationProviderPort

    @Binds
    @Singleton
    abstract fun bindExceptionalFailurePort(impl: TelemetryRouter): ExceptionalFailurePort

    @Binds
    @Singleton
    abstract fun bindCrashBoundary(impl: CrashBoundaryImpl): CrashBoundary

    @Binds
    @Singleton
    abstract fun bindCrashCollectionConsentPort(impl: CrashBoundaryImpl): CrashCollectionConsentPort
}
