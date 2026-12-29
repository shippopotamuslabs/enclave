package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemMutationDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemStateDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemSyncDao
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class StudioSyncDaos
    @Inject
    constructor(
        val libraryItemDao: LibraryItemDao,
        val libraryItemMutationDao: LibraryItemMutationDao,
        val libraryItemSyncDao: LibraryItemSyncDao,
        val libraryItemStateDao: LibraryItemStateDao,
        val libraryFolderDao: LibraryFolderDao,
    )
