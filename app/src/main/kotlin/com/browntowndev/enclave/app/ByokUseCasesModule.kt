package com.browntowndev.enclave.app

import com.browntowndev.enclave.application.usecase.byok.DeleteApiCredentialsUseCase
import com.browntowndev.enclave.application.usecase.byok.DeleteApiCredentialsUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.EnrollByokVaultCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.EnrollByokVaultCredentialUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.DeleteApiModelConfigurationUseCase
import com.browntowndev.enclave.application.usecase.byok.DeleteApiModelConfigurationUseCaseImpl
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
import com.browntowndev.enclave.application.usecase.byok.SaveApiModelConfigurationUseCase
import com.browntowndev.enclave.application.usecase.byok.SaveApiModelConfigurationUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCaseImpl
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

    @Binds
    @Singleton
    abstract fun bindEnrollByokVaultCredentialUseCase(impl: EnrollByokVaultCredentialUseCaseImpl): EnrollByokVaultCredentialUseCase

    @Binds
    @Singleton
    abstract fun bindDeleteByokVaultCredentialUseCase(impl: DeleteByokVaultCredentialUseCaseImpl): DeleteByokVaultCredentialUseCase

    @Binds
    @Singleton
    abstract fun bindEnrollVaultCredentialByServerIdUseCase(
        impl: com.browntowndev.enclave.application.usecase.byok.EnrollVaultCredentialByServerIdUseCaseImpl,
    ): com.browntowndev.enclave.application.usecase.byok.EnrollVaultCredentialByServerIdUseCase

    @Binds
    @Singleton
    abstract fun bindSaveApiModelConfigurationUseCase(impl: SaveApiModelConfigurationUseCaseImpl): SaveApiModelConfigurationUseCase

    @Binds
    @Singleton
    abstract fun bindDeleteApiModelConfigurationUseCase(impl: DeleteApiModelConfigurationUseCaseImpl): DeleteApiModelConfigurationUseCase

    @Binds
    @Singleton
    abstract fun bindSetDefaultModelUseCase(impl: SetDefaultModelUseCaseImpl): SetDefaultModelUseCase

    @Binds
    @Singleton
    abstract fun bindFetchOpenRouterModelEndpointsUseCase(
        impl: com.browntowndev.enclave.application.usecase.byok.FetchOpenRouterModelEndpointsUseCaseImpl,
    ): com.browntowndev.enclave.application.usecase.byok.FetchOpenRouterModelEndpointsUseCase
}
