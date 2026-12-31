package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.MessageCommittedInferencePromptDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageInferenceTelemetryDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageVisionAnalysisDao
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptingMessageCommittedInferencePromptDao
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomRepairSink
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Per-message inference metadata DAO providers: vision analysis and
 * inference telemetry rows, plus the committed inference prompt rows
 * (wrapped in the encrypting delegate).
 */
@Module
@InstallIn(SingletonComponent::class)
object DataMessageInferenceDaoModule {
    @Provides
    fun provideMessageVisionAnalysisDao(database: EnclaveDatabase): MessageVisionAnalysisDao = database.messageVisionAnalysisDao()

    @Provides
    fun provideMessageInferenceTelemetryDao(database: EnclaveDatabase): MessageInferenceTelemetryDao =
        database.messageInferenceTelemetryDao()

    @Provides
    fun provideMessageCommittedInferencePromptDao(
        database: EnclaveDatabase,
        healer: SensitivePersistenceSelfHealer,
        readRepairApplier: SensitiveRoomRepairSink,
    ): MessageCommittedInferencePromptDao =
        EncryptingMessageCommittedInferencePromptDao(
            database.messageCommittedInferencePromptDao(),
            healer,
            readRepairApplier,
        )
}
