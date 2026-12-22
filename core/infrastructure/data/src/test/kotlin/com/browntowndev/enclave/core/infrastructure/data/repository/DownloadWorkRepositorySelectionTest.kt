package com.browntowndev.enclave.core.infrastructure.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.impl.utils.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadFinalizeWorker
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadWorkKeys
import com.browntowndev.enclave.core.infrastructure.data.download.ModelDownloadWorker
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.download.ModelConfig
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.util.UUID

/**
 * ENC-863: when the download worker fails terminally (e.g. SHA-256
 * mismatch), WorkManager cascade-marks the dependent finalize worker
 * FAILED with EMPTY output (verified against work-runtime 2.12).
 * Selection must return the FAILED worker that carries the terminal
 * session/error output regardless of list order; otherwise the parser
 * sees the empty-output finalize failure, treats its missing session
 * as stale, and the UI freezes at full-size DOWNLOADING forever.
 */
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class DownloadWorkRepositorySelectionTest {
    private lateinit var repository: DownloadWorkRepository

    @BeforeEach
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration
                .Builder()
                .setTaskExecutor(SynchronousExecutor())
                .setExecutor(SynchronousExecutor())
                .build(),
        )
        repository =
            DownloadWorkRepository(
                WorkManager.getInstance(context),
                UnconfinedTestDispatcher(),
                FakeLoggingPort(),
            )
    }

    private fun workInfo(
        state: WorkInfo.State,
        workerClass: Class<*>,
        output: Data = Data.EMPTY,
    ): WorkInfo =
        WorkInfo(
            id = UUID.randomUUID(),
            state = state,
            tags = setOf(ModelConfig.WORK_TAG, workerClass.name),
            outputData = output,
            progress = Data.EMPTY,
            runAttemptCount = 0,
            generation = 0,
            constraints = Constraints.Builder().build(),
        )

    private fun failedDownloadOutput(): Data =
        Data
            .Builder()
            .putString(DownloadWorkKeys.KEY_SESSION_ID, "session-1")
            .putString(DownloadWorkKeys.KEY_WORKER_STAGE, DownloadWorkKeys.STAGE_DOWNLOAD)
            .putString(
                DownloadWorkKeys.KEY_ERROR_MESSAGE,
                "Failed to download model.gguf after 1 attempts: SHA-256 hash mismatch after download",
            ).build()

    @Test
    fun `selects failed downloader carrying session and error over empty-output failed finalizer listed first`() {
        val failedFinalizer =
            workInfo(WorkInfo.State.FAILED, DownloadFinalizeWorker::class.java)
        val failedDownloader =
            workInfo(
                WorkInfo.State.FAILED,
                ModelDownloadWorker::class.java,
                failedDownloadOutput(),
            )

        val selected = repository.selectBestWorkInfo(listOf(failedFinalizer, failedDownloader))

        assertEquals(failedDownloader.id, selected?.id)
        assertEquals(
            "session-1",
            selected?.outputData?.getString(DownloadWorkKeys.KEY_SESSION_ID),
        )
    }

    @Test
    fun `selects failed downloader carrying session and error over empty-output failed finalizer listed last`() {
        val failedFinalizer =
            workInfo(WorkInfo.State.FAILED, DownloadFinalizeWorker::class.java)
        val failedDownloader =
            workInfo(
                WorkInfo.State.FAILED,
                ModelDownloadWorker::class.java,
                failedDownloadOutput(),
            )

        val selected = repository.selectBestWorkInfo(listOf(failedDownloader, failedFinalizer))

        assertEquals(failedDownloader.id, selected?.id)
    }
}
