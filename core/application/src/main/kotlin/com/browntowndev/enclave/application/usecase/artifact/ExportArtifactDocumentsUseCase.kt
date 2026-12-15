package com.browntowndev.enclave.application.usecase.artifact

import com.browntowndev.enclave.domain.model.artifact.ArtifactExportDestination
import com.browntowndev.enclave.domain.model.artifact.ArtifactExportFormat
import com.browntowndev.enclave.domain.model.artifact.ArtifactExportOutcome
import com.browntowndev.enclave.domain.model.artifact.ExportArtifactDocumentsCommand
import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.media.ShareDocumentBytesInput
import com.browntowndev.enclave.application.port.docgen.DocumentGeneratorPort
import com.browntowndev.enclave.application.port.media.SaveBinaryToDownloadsPort
import com.browntowndev.enclave.application.port.media.ShareMediaPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject

open class ExportArtifactDocumentsUseCase
    @Inject
    constructor(
        private val documentGeneratorPort: DocumentGeneratorPort,
        private val shareMediaPort: ShareMediaPort,
        private val saveBinaryToDownloadsPort: SaveBinaryToDownloadsPort,
        private val ioDispatcher: CoroutineDispatcher,
    ) {
        companion object {
            private const val MAX_BASE_FILE_NAME_LENGTH = 120
        }

        open suspend operator fun invoke(command: ExportArtifactDocumentsCommand): Result<ArtifactExportOutcome> =
            try {
                val base = sanitizeBaseFileName(command.baseTitle)
                val json = command.documentJson
                val toShare = mutableListOf<ShareDocumentBytesInput>()
                val downloadedNames = mutableListOf<String>()

                suspend fun addPdf() {
                    val bytes =
                        withContext(ioDispatcher) {
                            documentGeneratorPort.generatePdfDocument(json).getOrThrow()
                        }
                    val name = "$base.pdf"
                    when (command.destination) {
                        ArtifactExportDestination.SHARE -> {
                            toShare.add(
                                ShareDocumentBytesInput(
                                    suggestedFileName = name,
                                    mimeType = MimeType.PDF.value,
                                    bytes = bytes,
                                ),
                            )
                        }
                        ArtifactExportDestination.DOWNLOAD -> {
                            saveBinaryToDownloadsPort.save(bytes, name, MimeType.PDF.value).getOrThrow()
                            downloadedNames.add(name)
                        }
                    }
                }

                suspend fun addWord() {
                    val bytes =
                        withContext(ioDispatcher) {
                            documentGeneratorPort.generateWordDocument(json).getOrThrow()
                        }
                    val name = "$base.docx"
                    when (command.destination) {
                        ArtifactExportDestination.SHARE -> {
                            toShare.add(
                                ShareDocumentBytesInput(
                                    suggestedFileName = name,
                                    mimeType = MimeType.WORD.value,
                                    bytes = bytes,
                                ),
                            )
                        }
                        ArtifactExportDestination.DOWNLOAD -> {
                            saveBinaryToDownloadsPort.save(bytes, name, MimeType.WORD.value).getOrThrow()
                            downloadedNames.add(name)
                        }
                    }
                }

                when (command.format) {
                    ArtifactExportFormat.PDF -> addPdf()
                    ArtifactExportFormat.WORD -> addWord()
                    ArtifactExportFormat.BOTH -> {
                        addPdf()
                        addWord()
                    }
                }

                val outcome =
                    when (command.destination) {
                        ArtifactExportDestination.SHARE -> {
                            shareMediaPort.shareDocumentBytes(toShare)
                            ArtifactExportOutcome.Shared(fileCount = toShare.size)
                        }
                        ArtifactExportDestination.DOWNLOAD -> {
                            ArtifactExportOutcome.Downloaded(savedDisplayNames = downloadedNames.toList())
                        }
                    }
                Result.success(outcome)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            // Error propagates unchanged: never wrapped into Result.failure.

        private fun sanitizeBaseFileName(title: String): String =
            title
                .replace("[^a-zA-Z0-9.-]".toRegex(), "_")
                .take(MAX_BASE_FILE_NAME_LENGTH)
                .trim('.')
                .ifBlank { "artifact" }
    }
