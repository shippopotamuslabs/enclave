package com.browntowndev.enclave.app

import com.browntowndev.enclave.application.usecase.settings.SettingsAuthUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsAuthUseCasesImpl
import com.browntowndev.enclave.application.usecase.settings.SettingsDataControlsUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsDataControlsUseCasesImpl
import com.browntowndev.enclave.application.usecase.settings.SettingsLiveVoiceUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsLiveVoiceUseCasesImpl
import com.browntowndev.enclave.application.usecase.settings.SettingsMediaUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsMediaUseCasesImpl
import com.browntowndev.enclave.application.usecase.settings.SettingsMemoriesUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsMemoriesUseCasesImpl
import com.browntowndev.enclave.application.usecase.settings.SettingsUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsUseCasesImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class SettingsUseCasesModulePart2 {
    @Binds
    @Singleton
    abstract fun bindSettingsLiveVoiceUseCases(impl: SettingsLiveVoiceUseCasesImpl): SettingsLiveVoiceUseCases

    @Binds
    @Singleton
    abstract fun bindSettingsMediaUseCases(impl: SettingsMediaUseCasesImpl): SettingsMediaUseCases

    @Binds
    @Singleton
    abstract fun bindSettingsAuthUseCases(impl: SettingsAuthUseCasesImpl): SettingsAuthUseCases

    @Binds
    @Singleton
    abstract fun bindSettingsMemoriesUseCases(impl: SettingsMemoriesUseCasesImpl): SettingsMemoriesUseCases

    @Binds
    @Singleton
    abstract fun bindSettingsDataControlsUseCases(impl: SettingsDataControlsUseCasesImpl): SettingsDataControlsUseCases

    @Binds
    @Singleton
    abstract fun bindSettingsUseCases(impl: SettingsUseCasesImpl): SettingsUseCases
}
