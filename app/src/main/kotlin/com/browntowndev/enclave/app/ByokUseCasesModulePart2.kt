package com.browntowndev.enclave.app

import com.browntowndev.enclave.application.usecase.byok.DeleteApiModelConfigurationUseCase
import com.browntowndev.enclave.application.usecase.byok.DeleteApiModelConfigurationUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.EnrollByokVaultCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.EnrollByokVaultCredentialUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.SaveApiModelConfigurationUseCase
import com.browntowndev.enclave.application.usecase.byok.SaveApiModelConfigurationUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.SaveByokCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.SaveByokCredentialUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCaseImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ByokUseCasesModulePart2 {
    @Binds
    @Singleton
    abstract fun bindEnrollByokVaultCredentialUseCase(impl: EnrollByokVaultCredentialUseCaseImpl): EnrollByokVaultCredentialUseCase

    @Binds
    @Singleton
    abstract fun bindSaveByokCredentialUseCase(impl: SaveByokCredentialUseCaseImpl): SaveByokCredentialUseCase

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
}
