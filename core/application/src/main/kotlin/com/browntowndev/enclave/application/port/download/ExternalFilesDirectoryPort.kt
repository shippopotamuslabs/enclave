package com.browntowndev.enclave.application.port.download

/**
 * App-specific external files directory, as an absolute path.
 *
 * On device this is the path of the directory [android.content.Context.getExternalFilesDir] returns for a null type.
 */
fun interface ExternalFilesDirectoryPort {
    fun externalFilesDir(): String?
}
