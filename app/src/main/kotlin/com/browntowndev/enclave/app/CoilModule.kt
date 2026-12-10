package com.browntowndev.enclave.app

import android.content.Context
import coil3.ImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.browntowndev.enclave.core.ui.util.EncryptedLocalMediaFetcher
import com.browntowndev.enclave.core.ui.util.StudioMediaFetcher
import com.browntowndev.enclave.application.media.EncryptedMediaFileCipher
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object CoilModule {
    @Provides
    @Singleton
    fun provideImageLoader(
        @ApplicationContext context: Context,
        okHttpClient: OkHttpClient,
        cryptoManager: CryptoManagerPort,
    ): ImageLoader =
        ImageLoader
            .Builder(context)
            .components {
                // ENC-356 slice C: encrypted-at-rest local media first, before any
                // fetcher that could hand ciphertext bytes to a decoder.
                add(
                    EncryptedLocalMediaFetcher.Factory(
                        cipher = EncryptedMediaFileCipher(cryptoManager),
                        managedRoots =
                            listOfNotNull(
                                context.filesDir,
                                context.cacheDir,
                                context.getExternalFilesDir(null),
                            ),
                    ),
                )
                // Add our custom fetcher for decrypted media
                // We add it before the default OkHttpNetworkFetcherFactory
                // so it can intercept the specific Firebase Storage URLs
                add(StudioMediaFetcher.Factory(cryptoManager, okHttpClient))
                add(OkHttpNetworkFetcherFactory(okHttpClient))
            }.build()
}
