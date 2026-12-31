package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.local.ArtifactBlockEmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemMutationDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemStateDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Library DAO providers: folders, items and their mutation/state splits,
 * plus artifact-block embeddings for library media.
 */
@Module
@InstallIn(SingletonComponent::class)
object DataLibraryDaoModule {
    @Provides
    fun provideLibraryFolderDao(database: EnclaveDatabase): LibraryFolderDao = database.libraryFolderDao()

    @Provides
    fun provideLibraryItemDao(database: EnclaveDatabase): LibraryItemDao = database.libraryItemDao()

    @Provides
    fun provideLibraryItemMutationDao(database: EnclaveDatabase): LibraryItemMutationDao = database.libraryItemMutationDao()

    @Provides
    fun provideLibraryItemStateDao(database: EnclaveDatabase): LibraryItemStateDao = database.libraryItemStateDao()

    @Provides
    fun provideArtifactBlockEmbeddingDao(database: EnclaveDatabase): ArtifactBlockEmbeddingDao = database.artifactBlockEmbeddingDao()
}
