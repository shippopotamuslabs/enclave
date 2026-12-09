package com.browntowndev.enclave.application.port.repository

interface ModelConfigProvider {
    /**
     * The fully resolved directory path where models are stored.
     */
    val modelsDirectoryPath: String
}
