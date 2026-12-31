package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.application.port.media.MediaSaverPort
import com.browntowndev.enclave.application.port.media.SaveBinaryToDownloadsPort
import com.browntowndev.enclave.application.port.media.ShareMediaPort
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidMediaSaver
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidSaveBinaryToDownloadsAdapter
import com.browntowndev.enclave.core.infrastructure.data.media.AndroidShareMediaAdapter
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Media output bindings: saving generated media, sharing it, and writing
 * binary payloads to Downloads. Capture and playback bindings live in
 * [DataMediaRepositoryModule].
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DataMediaOutputModule {
    @Binds
    @Singleton
    abstract fun bindMediaSaver(impl: AndroidMediaSaver): MediaSaverPort

    @Binds
    @Singleton
    abstract fun bindShareMediaPort(impl: AndroidShareMediaAdapter): ShareMediaPort

    @Binds
    @Singleton
    abstract fun bindSaveBinaryToDownloadsPort(impl: AndroidSaveBinaryToDownloadsAdapter): SaveBinaryToDownloadsPort
}
