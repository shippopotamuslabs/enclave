package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.LiveVoiceProviderPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.port.repository.MediaProviderPort
import com.browntowndev.enclave.application.port.repository.ModelConfigProviderPort
import com.browntowndev.enclave.application.port.repository.StudioPort
import com.browntowndev.enclave.application.port.repository.TtsProviderPort
import com.browntowndev.enclave.application.port.repository.UtilityModelPort
import com.browntowndev.enclave.core.infrastructure.data.repository.ActiveModelProviderImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.ApiModelRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.DefaultModelRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.LiveVoiceProviderRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.LocalModelRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.MediaProviderRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.ModelConfigProviderImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.StudioRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.TtsProviderRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.UtilityModelRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Local, API, voice, and studio model bindings. Moved unchanged from DataModule (ENC-797).
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataModelRepositoryModule {
    @Binds
    @Singleton
    abstract fun bindModelRegistry(impl: LocalModelRepositoryImpl): LocalModelPort

    @Binds
    @Singleton
    abstract fun bindUtilityModelRepository(impl: UtilityModelRepositoryImpl): UtilityModelPort

    @Binds
    @Singleton
    abstract fun bindModelConfigProvider(impl: ModelConfigProviderImpl): ModelConfigProviderPort

    @Binds
    @Singleton
    abstract fun bindActiveModelProvider(impl: ActiveModelProviderImpl): ActiveModelProviderPort

    @Binds
    @Singleton
    abstract fun bindDefaultModelRepository(impl: DefaultModelRepositoryImpl): DefaultModelPort

    @Binds
    @Singleton
    abstract fun bindApiModelRepository(impl: ApiModelRepositoryImpl): ApiModelPort

    @Binds
    @Singleton
    abstract fun bindTtsProviderRepository(impl: TtsProviderRepositoryImpl): TtsProviderPort

    @Binds
    @Singleton
    abstract fun bindLiveVoiceProviderRepository(impl: LiveVoiceProviderRepositoryImpl): LiveVoiceProviderPort

    @Binds
    @Singleton
    abstract fun bindMediaProviderRepository(impl: MediaProviderRepositoryImpl): MediaProviderPort

    @Binds
    @Singleton
    abstract fun bindStudioRepository(impl: StudioRepositoryImpl): StudioPort
}
