package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.FirestoreSyncPlaceholderDao
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Chat-sync DAO providers: the web-search source rows and Firestore sync
 * placeholder rows that [com.browntowndev.enclave.core.infrastructure.data.remote.firestore.ChatSyncDaos]
 * bundles for sync. Core chat/message DAOs live in [DataMessageDaoModule].
 */
@Module
@InstallIn(SingletonComponent::class)
object DataChatSyncDaoModule {
    @Provides
    fun provideWebSearchSourceDao(database: EnclaveDatabase): WebSearchSourceDao = database.webSearchSourceDao()

    @Provides
    fun provideFirestoreSyncPlaceholderDao(database: EnclaveDatabase): FirestoreSyncPlaceholderDao = database.firestoreSyncPlaceholderDao()
}
