package com.browntowndev.enclave.application.port.repository

interface ModelConfigProviderPort {
    /**
     * The fully resolved directory path where models are stored.
     */
    val modelsDirectoryPath: String
}
