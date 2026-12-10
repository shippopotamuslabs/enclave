package com.browntowndev.enclave.application.port.media

import kotlinx.coroutines.flow.Flow

interface AudioCapturePort {
    fun audioChunks(): Flow<FloatArray>
}
