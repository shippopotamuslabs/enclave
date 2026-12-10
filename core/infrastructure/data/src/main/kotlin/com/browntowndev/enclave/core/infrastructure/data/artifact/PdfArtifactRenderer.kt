package com.browntowndev.enclave.core.infrastructure.data.artifact

import android.content.Context
import android.os.Environment
import com.browntowndev.enclave.core.infrastructure.data.security.EncryptedMediaFileStore
import com.browntowndev.enclave.core.docgen.generatePdf
import com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationResult
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Renders an ArtifactGenerationResult into a professional PDF file using the Rust docgen library.
 */
@Singleton
class PdfArtifactRenderer
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val mediaStore: EncryptedMediaFileStore,
    ) {
        /**
         * Renders the artifact to a PDF file and returns the File handle.
         */
        suspend fun renderToPdf(
            result: ArtifactGenerationResult,
            fileName: String? = null,
        ): File =
            withContext(Dispatchers.IO) {
                val safeFileName = fileName ?: "Artifact_${System.currentTimeMillis()}.pdf"
                val file = File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), safeFileName)

                val bytes = generatePdf(result.request.content)
                mediaStore.writeEncryptedOrThrow(file, bytes)
                file
            }

        /** Decrypt-on-read for a rendered PDF (ENC-356 slice C); throws typed locked/corrupt failures. */
        suspend fun readRenderedPdfBytes(file: File): ByteArray? =
            withContext(Dispatchers.IO) {
                if (!file.exists()) null else mediaStore.readDecryptedOrNull(file)
            }
    }
