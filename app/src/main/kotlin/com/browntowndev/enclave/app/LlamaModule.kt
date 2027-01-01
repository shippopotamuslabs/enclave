package com.browntowndev.enclave.app

import com.browntowndev.enclave.application.port.inference.LlamaEnginePort
import com.browntowndev.enclave.application.qualifier.ChatReducerDispatcher
import com.browntowndev.enclave.application.qualifier.DefaultDispatcher
import com.browntowndev.enclave.core.infrastructure.inference.llama.JniLlamaEngine
import com.browntowndev.enclave.core.infrastructure.inference.llama.LlamaChatSessionManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import javax.inject.Singleton

/**
 * Hilt module for llama.cpp dispatchers.
 */
@Module
@InstallIn(SingletonComponent::class)
object LlamaDispatchersModule {
    @Provides
    @Singleton
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

    @Provides
    @Singleton
    @DefaultDispatcher
    fun provideDefaultDispatcher(): CoroutineDispatcher = Dispatchers.Default

    @OptIn(ExperimentalCoroutinesApi::class)
    @Provides
    @Singleton
    @ChatReducerDispatcher
    fun provideChatReducerDispatcher(): CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1)
}

/**
 * Hilt module for llama.cpp engine and session manager.
 *
 * NOTE: Engine and session manager are NOT singletons - each pipeline step gets its own
 * isolated instance to prevent state conflicts between pipeline stages.
 */
@Module
@InstallIn(SingletonComponent::class)
object LlamaEngineModule {
    @Provides
    fun provideLlamaEngine(ioDispatcher: CoroutineDispatcher): LlamaEnginePort = JniLlamaEngine(ioDispatcher)

    @Provides
    fun provideLlamaChatSessionManager(engine: LlamaEnginePort): LlamaChatSessionManager = LlamaChatSessionManager(engine)
}
