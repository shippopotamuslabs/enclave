package com.browntowndev.enclave.app

import com.browntowndev.enclave.application.usecase.byok.DeleteApiCredentialsUseCase
import com.browntowndev.enclave.application.usecase.byok.DeleteApiCredentialsUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.DeleteByokVaultCredentialUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.EnrollByokVaultCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.EnrollByokVaultCredentialUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.EnrollVaultCredentialByServerIdUseCase
import com.browntowndev.enclave.application.usecase.byok.EnrollVaultCredentialByServerIdUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.SaveApiCredentialsUseCase
import com.browntowndev.enclave.application.usecase.byok.SaveApiCredentialsUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.SaveByokCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.SaveByokCredentialUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.UpdateByokVaultCredentialUseCase
import com.browntowndev.enclave.application.usecase.byok.UpdateByokVaultCredentialUseCaseImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ByokCredentialUseCasesModule {
    @Binds
    @Singleton
    abstract fun bindSaveApiCredentialsUseCase(impl: SaveApiCredentialsUseCaseImpl): SaveApiCredentialsUseCase

    @Binds
    @Singleton
    abstract fun bindDeleteApiCredentialsUseCase(impl: DeleteApiCredentialsUseCaseImpl): DeleteApiCredentialsUseCase

    @Binds
    @Singleton
    abstract fun bindEnrollByokVaultCredentialUseCase(impl: EnrollByokVaultCredentialUseCaseImpl): EnrollByokVaultCredentialUseCase

    @Binds
    @Singleton
    abstract fun bindSaveByokCredentialUseCase(impl: SaveByokCredentialUseCaseImpl): SaveByokCredentialUseCase

    @Binds
    @Singleton
    abstract fun bindUpdateByokVaultCredentialUseCase(
        impl: UpdateByokVaultCredentialUseCaseImpl,
    ): UpdateByokVaultCredentialUseCase

    @Binds
    @Singleton
    abstract fun bindDeleteByokVaultCredentialUseCase(impl: DeleteByokVaultCredentialUseCaseImpl): DeleteByokVaultCredentialUseCase

    @Binds
    @Singleton
    abstract fun bindEnrollVaultCredentialByServerIdUseCase(
        impl: EnrollVaultCredentialByServerIdUseCaseImpl,
    ): EnrollVaultCredentialByServerIdUseCase
}
