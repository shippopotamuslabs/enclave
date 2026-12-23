package com.browntowndev.enclave.core.infrastructure.data.download

import android.content.Context
import com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort
import com.browntowndev.enclave.domain.model.download.ExternalFilesDir
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AndroidExternalFilesDirectory
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) : ExternalFilesDirectoryPort {
        override fun externalFilesDir(): ExternalFilesDir? =
            context.getExternalFilesDir(null)?.absolutePath?.let { ExternalFilesDir(it) }
    }
