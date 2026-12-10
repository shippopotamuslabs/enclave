package com.browntowndev.enclave.feature.chat.di

import com.browntowndev.enclave.application.usecase.inference.InferenceLockManager
import com.browntowndev.enclave.application.usecase.inference.InferenceLockManagerImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class InferenceUseCasesModule {
    @Binds
    @Singleton
    abstract fun bindInferenceLockManager(impl: InferenceLockManagerImpl): InferenceLockManager
}
