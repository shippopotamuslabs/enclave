package com.browntowndev.enclave.core.infrastructure.data.repository

import android.content.Context
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.application.port.repository.ModelConfigProviderPort
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Data layer implementation of ModelConfigProviderPort.
 *
 * Provides access to configuration constants and the models directory,
 * allowing the domain layer to remain independent of data layer specifics.
 * Handles Android-specific Context internally to construct the models directory path.
 *
 * @param context Android Context for accessing external files directory
 */
@Singleton
class ModelConfigProviderImpl
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : ModelConfigProviderPort {
        override val modelsDirectoryPath: String
            get() = File(context.getExternalFilesDir(null), ModelConfig.MODELS_DIR).absolutePath
    }
