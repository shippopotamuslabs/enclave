package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.repository.LibraryFolderPort
import com.browntowndev.enclave.application.port.repository.LibraryItemPort
import com.browntowndev.enclave.application.port.repository.LibraryItemStatePort
import com.browntowndev.enclave.application.port.repository.LibraryPdfRenderPort
import com.browntowndev.enclave.core.infrastructure.data.repository.LibraryFolderRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.LibraryItemRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.LibraryItemStateRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.sync.LibraryPdfPageRenderAdapter
import dagger.Binds
import dagger.Module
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
}
