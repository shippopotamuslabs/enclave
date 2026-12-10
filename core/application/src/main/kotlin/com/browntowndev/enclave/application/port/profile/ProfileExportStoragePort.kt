package com.browntowndev.enclave.application.port.profile

import java.io.File
import java.io.InputStream

/**
 * Files the profile-export importer reads and the cache directory it stages into.
 *
 * On device [cacheDir] is [android.content.Context.getCacheDir], and [openInputStream]
 * opens the URI through the application content resolver.
 */
interface ProfileExportStoragePort {
    fun cacheDir(): File

    fun openInputStream(uri: String): InputStream?
}
