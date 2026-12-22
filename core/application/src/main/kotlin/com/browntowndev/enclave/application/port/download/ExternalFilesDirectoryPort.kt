package com.browntowndev.enclave.application.port.download

import com.browntowndev.enclave.domain.model.download.ExternalFilesDir

/**
 * App-specific external files directory, as a typed handle.
 *
 * On device this is the path of the directory [android.content.Context.getExternalFilesDir] returns for a null type.
 */
fun interface ExternalFilesDirectoryPort {
    fun externalFilesDir(): ExternalFilesDir?
}
