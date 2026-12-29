package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.repository.LibraryFileStorePort
import com.browntowndev.enclave.application.port.repository.LibraryItemTitlePort
import com.browntowndev.enclave.application.port.repository.LivingPublishGatePort
import com.browntowndev.enclave.core.infrastructure.data.repository.LibraryFileStoreImpl
import com.browntowndev.enclave.core.infrastructure.data.repository.LivingPublishGateImpl
import com.browntowndev.enclave.core.infrastructure.data.sync.LibraryItemTitleExtractor
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Library file/title port bindings for CAC ingest (ENC-1091). */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataLibraryFileModule {
    @Binds
    @Singleton
    abstract fun bindLibraryFileStorePort(impl: LibraryFileStoreImpl): LibraryFileStorePort

    @Binds
    @Singleton
    abstract fun bindLibraryItemTitlePort(impl: LibraryItemTitleExtractor): LibraryItemTitlePort

    @Binds
    @Singleton
    abstract fun bindLivingPublishGatePort(impl: LivingPublishGateImpl): LivingPublishGatePort
}
