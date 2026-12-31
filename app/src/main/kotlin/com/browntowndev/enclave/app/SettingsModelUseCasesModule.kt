package com.browntowndev.enclave.app

import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCasesImpl
import com.browntowndev.enclave.application.usecase.settings.SettingsAssignmentUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsAssignmentUseCasesImpl
import com.browntowndev.enclave.application.usecase.settings.SettingsLocalModelUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsLocalModelUseCasesImpl
import com.browntowndev.enclave.application.usecase.settings.SettingsPreferencesUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsPreferencesUseCasesImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class SettingsModelUseCasesModule {
    @Binds
    @Singleton
    abstract fun bindSettingsPreferencesUseCases(impl: SettingsPreferencesUseCasesImpl): SettingsPreferencesUseCases

    @Binds
    @Singleton
    abstract fun bindSettingsLocalModelUseCases(impl: SettingsLocalModelUseCasesImpl): SettingsLocalModelUseCases

    @Binds
    @Singleton
    abstract fun bindSettingsApiProviderUseCases(impl: SettingsApiProviderUseCasesImpl): SettingsApiProviderUseCases

    @Binds
    @Singleton
    abstract fun bindSettingsAssignmentUseCases(impl: SettingsAssignmentUseCasesImpl): SettingsAssignmentUseCases
}
