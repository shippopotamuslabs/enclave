package com.browntowndev.enclave.core.infrastructure.data.download

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.impl.utils.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.core.infrastructure.data.repository.DownloadWorkRepository
import com.browntowndev.enclave.core.infrastructure.data.remote.download.FakeDownloadSessionState
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * ENC-863: the terminal SHA-256 failure must reach the UI state. The
 * screen triggers a parse from its own observer collection; if the
 * parser adapter serves a stale asynchronously-cached WorkInfo, the
 * parse applies the pre-failure RUNNING update and no further emission
 * ever re-triggers it — the screen freezes at full size. Parsing must
 * observe the terminal work already present in WorkManager.
 */
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class DownloadProgressParserAdapterTest {
    private lateinit var workManager: WorkManager
    private lateinit var repository: DownloadWorkRepository
    private lateinit var sessionState: FakeDownloadSessionState

    @BeforeEach
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val config =
            Configuration
                .Builder()
                .setTaskExecutor(SynchronousExecutor())
                .setExecutor(SynchronousExecutor())
                .setWorkerFactory(FailingDownloadWorkerFactory)
                .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
        workManager = WorkManager.getInstance(context)
        repository = DownloadWorkRepository(workManager, UnconfinedTestDispatcher(), FakeLoggingPort())
        sessionState = FakeDownloadSessionState()
        sessionState.currentSessionId = SESSION_ID
    }

    private object FailingDownloadWorkerFactory : WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker =
            object : ListenableWorker(appContext, workerParameters) {
                override fun startWork(): ListenableFuture<Result> =
                    if (workerClassName == ModelDownloadWorker::class.java.name) {
                        Futures.immediateFuture(
                            Result.failure(
                                Data
                                    .Builder()
                                    .putString(DownloadWorkKeys.KEY_SESSION_ID, SESSION_ID)
                                    .putString(DownloadWorkKeys.KEY_WORKER_STAGE, DownloadWorkKeys.STAGE_DOWNLOAD)
                                    .putString(
                                        DownloadWorkKeys.KEY_ERROR_MESSAGE,
                                        "Failed: SHA-256 hash mismatch after download",
                                    ).build(),
                            ),
                        )
                    } else {
                        Futures.immediateFuture(Result.success(Data.EMPTY))
                    }
            }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `parseProgress returns ERROR update for terminal failed download already in WorkManager`() =
        runTest {
            val download =
                OneTimeWorkRequestBuilder<ModelDownloadWorker>()
                    .addTag(ModelConfig.WORK_TAG)
                    .addTag(ModelDownloadWorker::class.java.name)
                    .build()
            val finalize =
                OneTimeWorkRequestBuilder<DownloadFinalizeWorker>()
                    .addTag(ModelConfig.WORK_TAG)
                    .addTag(DownloadFinalizeWorker::class.java.name)
                    .build()
            workManager
                .beginUniqueWork(ModelConfig.WORK_TAG, ExistingWorkPolicy.REPLACE, download)
                .then(finalize)
                .enqueue()
                .result
                .get()

            // Wait until the terminal failure is visible in WorkManager's DB
            // (the moment the screen's observer would fire), then parse
            // immediately — before any asynchronous cache could catch up.
            var terminal: WorkInfo? = null
            var attempts = 0
            while (terminal == null && attempts < 50) {
                terminal = repository.getCurrentWorkInfo()?.takeIf { it.state == WorkInfo.State.FAILED }
                attempts++
            }
            assertNotNull(terminal, "expected terminal FAILED work in WorkManager")

            val adapter =
                DownloadProgressParserAdapter(
                    repository,
                    WorkProgressParser(sessionState, TestClock(), FakeLoggingPort()),
                )
            val update = adapter.parseProgress(emptyList())

            assertNotNull(update, "terminal failure must produce a progress update")
            assertEquals(DownloadStatus.ERROR, update!!.status)
            assertEquals("Failed: SHA-256 hash mismatch after download", update.errorMessage)
        }

    private companion object {
        const val SESSION_ID = "enc863-session"
    }
}
