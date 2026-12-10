package com.browntowndev.enclave.core.infrastructure.inference.di

import com.browntowndev.enclave.core.infrastructure.inference.AnthropicClientProviderPort
import com.browntowndev.enclave.core.infrastructure.inference.AnthropicInferenceClientProvider
import com.browntowndev.enclave.core.infrastructure.inference.GoogleGenAiClientProviderPort
import com.browntowndev.enclave.core.infrastructure.inference.GoogleGenAiInferenceClientProvider
import com.browntowndev.enclave.core.infrastructure.inference.OpenAiClientProviderPort
import com.browntowndev.enclave.core.infrastructure.inference.OpenAiInferenceClientProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ApiClientProviderModule {
    @Binds
    @Singleton
    abstract fun bindOpenAiClientProvider(impl: OpenAiInferenceClientProvider): OpenAiClientProviderPort

    @Binds
    @Singleton
    abstract fun bindAnthropicClientProvider(impl: AnthropicInferenceClientProvider): AnthropicClientProviderPort

    @Binds
    @Singleton
    abstract fun bindGoogleGenAiClientProvider(impl: GoogleGenAiInferenceClientProvider): GoogleGenAiClientProviderPort
}
