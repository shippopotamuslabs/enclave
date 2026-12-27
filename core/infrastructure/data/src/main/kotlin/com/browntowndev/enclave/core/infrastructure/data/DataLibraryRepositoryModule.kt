package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.repository.LibraryFolderPort
import com.browntowndev.enclave.application.port.repository.LibraryItemPort
import com.browntowndev.enclave.core.infrastructure.data.repository.LibraryFolderRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.LibraryItemRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Library folder and item repository bindings (ENC-1084).
 * Split from [DataModelRepositoryModule] to keep each module under Detekt TooManyFunctions.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataLibraryRepositoryModule {
    @Binds
    @Singleton
    abstract fun bindLibraryFolderRepository(impl: LibraryFolderRepositoryImpl): LibraryFolderPort

    @Binds
    @Singleton
    abstract fun bindLibraryItemRepository(impl: LibraryItemRepositoryImpl): LibraryItemPort
}
