package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemStateDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Living-document state DAO provider, split from DataContentDaoModulePart2
 * for ENC-1088 (TooManyFunctions). Bindings unchanged.
 */
@Module
@InstallIn(SingletonComponent::class)
object DataContentDaoModulePart3 {
    @Provides
    fun provideLibraryItemStateDao(database: EnclaveDatabase): LibraryItemStateDao = database.libraryItemStateDao()
}
