package com.browntowndev.enclave.application.port.download

import java.io.File

/**
 * App-specific external files directory.
 *
 * On device this is the directory [android.content.Context.getExternalFilesDir] returns for a null type.
 */
fun interface ExternalFilesDirectoryPort {
    fun externalFilesDir(): File?
}
