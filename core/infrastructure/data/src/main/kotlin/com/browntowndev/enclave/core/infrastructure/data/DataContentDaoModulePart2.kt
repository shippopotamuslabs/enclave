package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.local.ArtifactBlockEmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.CleanupDao
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemMutationDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemStateDao
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileAnalysisRunDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileFindingsDao
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptingProfileCorpusDao
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptingProfileFindingsDao
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomRepairSink
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Remaining model, studio, and profile DAO providers, split from
 * DataContentDaoModule for ENC-938 (TooManyFunctions). Bindings unchanged.
 * ENC-1064: absorbed the library-item state DAO provider; the sync
 * DAO provider moved to DataLibraryRepositoryModule.
 */
@Module
@InstallIn(SingletonComponent::class)
object DataContentDaoModulePart2 {
    @Provides
    fun provideMediaProviderDao(database: EnclaveDatabase): MediaProviderDao = database.mediaProviderDao()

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

    @Provides
    fun provideCleanupDao(database: EnclaveDatabase): CleanupDao = database.cleanupDao()

    @Provides
    fun provideProfileCorpusDao(
        database: EnclaveDatabase,
        healer: SensitivePersistenceSelfHealer,
        readRepairApplier: SensitiveRoomRepairSink,
    ): ProfileCorpusDao = EncryptingProfileCorpusDao(database.profileCorpusDao(), healer, readRepairApplier)

    @Provides
    fun provideProfileFindingsDao(
        database: EnclaveDatabase,
        healer: SensitivePersistenceSelfHealer,
        readRepairApplier: SensitiveRoomRepairSink,
    ): ProfileFindingsDao = EncryptingProfileFindingsDao(database.profileFindingsDao(), healer, readRepairApplier)

    @Provides
    fun provideProfileAnalysisRunDao(database: EnclaveDatabase): ProfileAnalysisRunDao = database.profileAnalysisRunDao()
}
