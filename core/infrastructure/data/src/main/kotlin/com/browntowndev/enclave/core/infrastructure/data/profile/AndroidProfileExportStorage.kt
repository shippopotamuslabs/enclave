package com.browntowndev.enclave.core.infrastructure.data.profile

import android.content.Context
import android.net.Uri
import com.browntowndev.enclave.application.port.profile.ProfileExportStoragePort
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AndroidProfileExportStorage
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) : ProfileExportStoragePort {
        override fun cacheDir(): File = context.cacheDir

        override fun openInputStream(uri: String): InputStream? = context.contentResolver.openInputStream(Uri.parse(uri))
    }
