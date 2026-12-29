package com.browntowndev.enclave.core.infrastructure.data

import android.content.Context

import com.browntowndev.enclave.application.port.cloud.CloudStoragePort
import com.browntowndev.enclave.application.port.inference.EmbeddingRegenerationEnqueuePort
import com.browntowndev.enclave.application.port.inference.EmbeddingRegenerationStorePort
import com.browntowndev.enclave.application.port.profile.ProfileAnalysisRunnerPort
import com.browntowndev.enclave.application.port.repository.LibraryPreviewPort
import com.browntowndev.enclave.application.port.sync.LibraryBlobDownloadSyncPort
import com.browntowndev.enclave.application.port.sync.LibraryBlobUploadSyncPort
import com.browntowndev.enclave.application.port.repository.MessageFileCloudSyncPort
import com.browntowndev.enclave.core.infrastructure.data.sync.EmbeddingRegenerationEnqueueAdapter
import com.browntowndev.enclave.core.infrastructure.data.sync.EmbeddingRegenerationStoreAdapter
import com.browntowndev.enclave.core.infrastructure.data.sync.FirebaseCloudStorageAdapter
import com.browntowndev.enclave.core.docgen.generatePdf
import com.browntowndev.enclave.core.infrastructure.data.sync.LibraryBlobDownloadSyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.sync.LibraryBlobUploadSyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.sync.LibraryPreviewAdapter
import com.browntowndev.enclave.core.infrastructure.data.sync.LibraryPreviewRenderers
import com.browntowndev.enclave.core.infrastructure.data.sync.decodeImagePreviewPng
import com.browntowndev.enclave.core.infrastructure.data.sync.htmlSnapshotPreviewPng
import com.browntowndev.enclave.core.infrastructure.data.sync.pdfPagePreviewPng
import com.browntowndev.enclave.core.infrastructure.data.sync.videoFramePreviewPng
import com.browntowndev.enclave.core.infrastructure.data.sync.MessageFileCloudSyncAdapter
import dagger.Module
import dagger.Provides
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.InstallIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Cloud sync and embedding-regeneration providers. Moved unchanged from DataModule (ENC-797).
 */
@Module
@InstallIn(SingletonComponent::class)
object DataSyncProvidesModule {
    private const val MAX_DOCUMENT_JSON_PREVIEW_BYTES: Int = 4 * 1024 * 1024
    private const val DOCUMENT_JSON_PREVIEW_TIMEOUT_MS: Long = 15_000L

    @Provides
    @Singleton
    fun provideCloudStoragePort(adapter: FirebaseCloudStorageAdapter): CloudStoragePort = adapter

    @Provides
    @Singleton
    fun provideLibraryBlobUploadSyncPort(adapter: LibraryBlobUploadSyncAdapter): LibraryBlobUploadSyncPort = adapter

    @Provides
    @Singleton
    fun provideLibraryBlobDownloadSyncPort(adapter: LibraryBlobDownloadSyncAdapter): LibraryBlobDownloadSyncPort = adapter

    @Provides
    @Singleton
    fun provideLibraryPreviewPort(adapter: LibraryPreviewAdapter): LibraryPreviewPort = adapter

    @Provides
    @Singleton
    fun provideLibraryPreviewRenderers(
        @ApplicationContext context: Context,
    ): LibraryPreviewRenderers {
        val pdfPage: (ByteArray) -> ByteArray? = { bytes -> pdfPagePreviewPng(context.cacheDir, bytes) }
        return LibraryPreviewRenderers(
            imagePreview = ::decodeImagePreviewPng,
            videoFrame = { bytes -> videoFramePreviewPng(context.cacheDir, bytes) },
            pdfPage = pdfPage,
            htmlSnapshot = { html -> htmlSnapshotPreviewPng(context, html) },
            documentJson = { documentJson ->
                // Bounded rendition (ENC-1278): oversized or slow documents
                // degrade to the type tile instead of parsing unbounded input.
                if (documentJson.toByteArray(Charsets.UTF_8).size > MAX_DOCUMENT_JSON_PREVIEW_BYTES) {
                    null
                } else {
                    withContext(Dispatchers.IO) {
                        withTimeoutOrNull(DOCUMENT_JSON_PREVIEW_TIMEOUT_MS) {
                            pdfPage(generatePdf(documentJson))
                        }
                    }
                }
            },
        )
    }

    @Provides
    @Singleton
    fun provideMessageFileCloudSyncPort(adapter: MessageFileCloudSyncAdapter): MessageFileCloudSyncPort = adapter

    @Provides
    @Singleton
    fun provideEmbeddingRegenerationStorePort(adapter: EmbeddingRegenerationStoreAdapter): EmbeddingRegenerationStorePort = adapter

    @Provides
    @Singleton
    fun provideEmbeddingRegenerationEnqueuePort(adapter: EmbeddingRegenerationEnqueueAdapter): EmbeddingRegenerationEnqueuePort = adapter

    @Provides
    @Singleton
    fun provideProfileAnalysisRunnerPort(
        orchestrator: com.browntowndev.enclave.core.infrastructure.data.profile.analysis.ProfileAnalysisOrchestrator,
    ): ProfileAnalysisRunnerPort = orchestrator
}
