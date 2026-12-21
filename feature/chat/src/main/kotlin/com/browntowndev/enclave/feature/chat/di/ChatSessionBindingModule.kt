package com.browntowndev.enclave.feature.chat.di

import com.browntowndev.enclave.feature.chat.delegates.ActiveChatIdOwner
import com.browntowndev.enclave.feature.chat.delegates.InferenceOrchestrator
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ViewModelComponent
import dagger.hilt.android.scopes.ViewModelScoped

@Module
@InstallIn(ViewModelComponent::class)
abstract class ChatSessionBindingModule {
    @Binds
    @ViewModelScoped
    abstract fun bindActiveChatIdOwner(impl: InferenceOrchestrator): ActiveChatIdOwner
}
