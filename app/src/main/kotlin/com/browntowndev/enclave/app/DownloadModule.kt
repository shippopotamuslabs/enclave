package com.browntowndev.enclave.app

import com.browntowndev.enclave.core.infrastructure.data.download.DownloadWorkScheduler
import com.browntowndev.enclave.core.infrastructure.data.repository.ModelConfigProviderImpl
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.application.port.download.DownloadWorkSchedulerPort
import com.browntowndev.enclave.application.port.repository.ModelConfigProviderPort
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DownloadModule {
    @Provides
    @Singleton
    fun provideModelConfig(): ModelConfig = ModelConfig
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DownloadPortModule {
    @Binds
    @Singleton
    abstract fun bindModelConfigProvider(modelConfigProviderImpl: ModelConfigProviderImpl): ModelConfigProviderPort

    @Binds
    @Singleton
    abstract fun bindDownloadWorkSchedulerPort(impl: DownloadWorkScheduler): DownloadWorkSchedulerPort
}
