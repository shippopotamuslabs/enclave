package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.repository.LibraryFolderPort
import com.browntowndev.enclave.application.port.repository.LibraryItemPort
import com.browntowndev.enclave.application.port.repository.LibraryItemStatePort
import com.browntowndev.enclave.application.port.repository.LibraryOfficeRenderPort
import com.browntowndev.enclave.application.port.repository.LibraryPdfRenderPort
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemSyncDao
import com.browntowndev.enclave.core.infrastructure.data.office.LibraryOfficeRenderAdapter
import com.browntowndev.enclave.core.infrastructure.data.repository.LibraryFolderRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.LibraryItemRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.LibraryItemStateRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.sync.LibraryPdfPageRenderAdapter
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Hilt bindings for library folder and item repositories. */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataLibraryRepositoryModule {
    @Binds
    @Singleton
    abstract fun bindLibraryFolderRepository(impl: LibraryFolderRepositoryImpl): LibraryFolderPort

    @Binds
    @Singleton
    abstract fun bindLibraryItemRepository(impl: LibraryItemRepositoryImpl): LibraryItemPort

    @Binds
    @Singleton
    abstract fun bindLibraryItemStateRepository(impl: LibraryItemStateRepositoryImpl): LibraryItemStatePort

    @Binds
    @Singleton
    abstract fun bindLibraryPdfRenderAdapter(impl: LibraryPdfPageRenderAdapter): LibraryPdfRenderPort

    @Binds
    @Singleton
    abstract fun bindLibraryOfficeRenderAdapter(impl: LibraryOfficeRenderAdapter): LibraryOfficeRenderPort

    /** ENC-1064 rebalance: holds the library-item sync DAO provider. The provider lives in the companion because a static @Provides may sit beside abstract @Binds methods in this module. */
    companion object {
        @Provides
        fun provideLibraryItemSyncDao(database: EnclaveDatabase): LibraryItemSyncDao = database.libraryItemSyncDao()
    }
}
