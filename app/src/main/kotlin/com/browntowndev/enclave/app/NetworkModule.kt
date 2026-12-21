package com.browntowndev.enclave.app

import com.browntowndev.enclave.application.qualifier.CacHttpClient
import com.browntowndev.enclave.application.qualifier.DownloadHttpClient
import com.browntowndev.enclave.core.infrastructure.inference.withSafeRedirects
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.Call
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    private const val CONNECT_TIMEOUT_SECONDS = 30L
    private const val READ_TIMEOUT_MINUTES = 5L
    private const val WRITE_TIMEOUT_SECONDS = 60L
    private const val CAC_READ_TIMEOUT_SECONDS = 30L
    private const val CAC_WRITE_TIMEOUT_SECONDS = 30L

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient =
        OkHttpClient
            .Builder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_MINUTES, TimeUnit.MINUTES)
            .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
            .withSafeRedirects()

    @Provides
    @Singleton
    @DownloadHttpClient
    fun provideDownloadOkHttpClient(): OkHttpClient =
        OkHttpClient
            .Builder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_MINUTES, TimeUnit.MINUTES)
            .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

    // Dedicated CAC MCP client (ENC-386): redirects off, and deliberately no
    // logging interceptor so the bearer password can never reach logs.
    // Long-running session.exec calls override the call timeout per request.
    @Provides
    @Singleton
    @CacHttpClient
    fun provideCacOkHttpClient(): OkHttpClient =
        OkHttpClient
            .Builder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(CAC_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(CAC_WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

    @Provides
    @Singleton
    fun provideCallFactory(okHttpClient: OkHttpClient): Call.Factory = okHttpClient
}
