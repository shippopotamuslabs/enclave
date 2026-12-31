package com.browntowndev.enclave.app

import com.browntowndev.enclave.application.usecase.settings.SettingsLiveVoiceUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsLiveVoiceUseCasesImpl
import com.browntowndev.enclave.application.usecase.settings.SettingsMediaUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsMediaUseCasesImpl
import com.browntowndev.enclave.application.usecase.settings.SettingsTtsUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsTtsUseCasesImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class SettingsVoiceMediaUseCasesModule {
    @Binds
    @Singleton
    abstract fun bindSettingsTtsUseCases(impl: SettingsTtsUseCasesImpl): SettingsTtsUseCases

    @Binds
    @Singleton
    abstract fun bindSettingsLiveVoiceUseCases(impl: SettingsLiveVoiceUseCasesImpl): SettingsLiveVoiceUseCases

    @Binds
    @Singleton
    abstract fun bindSettingsMediaUseCases(impl: SettingsMediaUseCasesImpl): SettingsMediaUseCases
}
