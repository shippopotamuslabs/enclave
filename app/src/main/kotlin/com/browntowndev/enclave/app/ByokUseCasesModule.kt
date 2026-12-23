package com.browntowndev.enclave.app

import com.browntowndev.enclave.application.usecase.byok.DeleteApiCredentialsUseCase
import com.browntowndev.enclave.application.usecase.byok.DeleteApiCredentialsUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.FetchApiProviderModelDetailUseCase
import com.browntowndev.enclave.application.usecase.byok.FetchApiProviderModelDetailUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.FetchApiProviderModelsUseCase
import com.browntowndev.enclave.application.usecase.byok.FetchApiProviderModelsUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.GetApiModelAssetsUseCase
import com.browntowndev.enclave.application.usecase.byok.GetApiModelAssetsUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCase
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.SaveApiCredentialsUseCase
import com.browntowndev.enclave.application.usecase.byok.SaveApiCredentialsUseCaseImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ByokUseCasesModule {
    @Binds
    @Singleton
    abstract fun bindGetApiModelAssetsUseCase(impl: GetApiModelAssetsUseCaseImpl): GetApiModelAssetsUseCase

    @Binds
    @Singleton
    abstract fun bindGetDefaultModelsUseCase(impl: GetDefaultModelsUseCaseImpl): GetDefaultModelsUseCase

    @Binds
    @Singleton
    abstract fun bindSaveApiCredentialsUseCase(impl: SaveApiCredentialsUseCaseImpl): SaveApiCredentialsUseCase

    @Binds
    @Singleton
    abstract fun bindFetchApiProviderModelsUseCase(impl: FetchApiProviderModelsUseCaseImpl): FetchApiProviderModelsUseCase

    @Binds
    @Singleton
    abstract fun bindFetchApiProviderModelDetailUseCase(impl: FetchApiProviderModelDetailUseCaseImpl): FetchApiProviderModelDetailUseCase

    @Binds
    @Singleton
    abstract fun bindDeleteApiCredentialsUseCase(impl: DeleteApiCredentialsUseCaseImpl): DeleteApiCredentialsUseCase
}
