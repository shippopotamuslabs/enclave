package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.inference.PipelineStateSerializer
import com.browntowndev.enclave.application.port.inference.ToolArgumentsCodecPort
import com.browntowndev.enclave.application.port.inference.ToolSearchResolverPort
import com.browntowndev.enclave.application.port.repository.PipelineStatePort
import com.browntowndev.enclave.application.port.repository.TransactionProvider
import com.browntowndev.enclave.core.infrastructure.data.repository.PipelineStateRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.PipelineStateSerializerImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.RoomTransactionProvider
import com.browntowndev.enclave.core.infrastructure.data.toolarguments.ToolArgumentsCodecPortImpl
import com.browntowndev.enclave.core.infrastructure.data.toolsearch.ToolSearchResolverImpl
import com.browntowndev.enclave.application.port.inference.CommittedInferencePromptPort
import com.browntowndev.enclave.application.port.inference.ToolExecutionEventPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.core.infrastructure.data.inference.RoomCommittedInferencePromptStore
import com.browntowndev.enclave.core.infrastructure.data.repository.CompositeToolExecutor
import com.browntowndev.enclave.core.infrastructure.data.repository.ToolExecutionEventBus
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Pipeline, tool, and committed-prompt bindings. Moved unchanged from DataModule (ENC-797).
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataToolingRepositoryModule {
    @Binds
    @Singleton
    abstract fun bindPipelineStateRepository(impl: PipelineStateRepositoryImpl): PipelineStatePort

    @Binds
    @Singleton
    abstract fun bindPipelineStateSerializer(impl: PipelineStateSerializerImpl): PipelineStateSerializer

    @Binds
    @Singleton
    abstract fun bindToolArgumentsCodecPort(impl: ToolArgumentsCodecPortImpl): ToolArgumentsCodecPort

    @Binds
    @Singleton
    abstract fun bindToolSearchResolverPort(impl: ToolSearchResolverImpl): ToolSearchResolverPort

    @Binds
    @Singleton
    abstract fun bindTransactionProvider(impl: RoomTransactionProvider): TransactionProvider

    @Binds
    @Singleton
    abstract fun bindToolExecutor(impl: CompositeToolExecutor): ToolExecutorPort

    @Binds
    @Singleton
    abstract fun bindToolExecutionEventPort(impl: ToolExecutionEventBus): ToolExecutionEventPort

    @Binds
    @Singleton
    abstract fun bindCommittedInferencePromptPort(impl: RoomCommittedInferencePromptStore): CommittedInferencePromptPort
}
