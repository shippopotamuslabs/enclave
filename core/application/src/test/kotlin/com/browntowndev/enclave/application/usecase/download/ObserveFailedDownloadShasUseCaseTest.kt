package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.core.testing.download.FakeModelDownloadOrchestrator
import com.browntowndev.enclave.domain.model.download.DownloadState
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.FileProgress
import com.browntowndev.enclave.domain.model.download.FileStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ObserveFailedDownloadShasUseCaseTest {
    @Test
    fun `emits only lowercased failed file shas`() =
        runTest {
            val orchestrator = FakeModelDownloadOrchestrator()
            orchestrator.downloadStateFlow.value =
                DownloadState(
                    status = DownloadStatus.DOWNLOADING,
                    currentDownloads =
                        listOf(
                            FileProgress(
                                filename = "a.bin",
                                sha256 = "ABC123",
                                bytesDownloaded = 10L,
                                totalBytes = 100L,
                                status = FileStatus.FAILED,
                            ),
                            FileProgress(
                                filename = "b.bin",
                                sha256 = "DEF456",
                                bytesDownloaded = 50L,
                                totalBytes = 100L,
                                status = FileStatus.DOWNLOADING,
                            ),
                        ),
                )

            val failedShas = ObserveFailedDownloadShasUseCase(orchestrator)().first()

            assertEquals(setOf("abc123"), failedShas)
        }
}
