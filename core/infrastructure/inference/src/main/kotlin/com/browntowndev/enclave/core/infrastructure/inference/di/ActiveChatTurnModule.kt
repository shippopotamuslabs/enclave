package com.browntowndev.enclave.core.infrastructure.inference.di

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.infrastructure.inference.ActiveChatTurnStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ActiveChatTurnModule {
    @Binds
    @Singleton
    abstract fun bindActiveChatTurnSnapshotPort(store: ActiveChatTurnStore): ActiveChatTurnSnapshotPort
}
