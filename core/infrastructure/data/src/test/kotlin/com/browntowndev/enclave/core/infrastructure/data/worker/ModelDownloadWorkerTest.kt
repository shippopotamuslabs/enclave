package com.browntowndev.enclave.core.infrastructure.data.worker

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.browntowndev.enclave.application.port.download.DownloadSpeedTrackerPort
import com.browntowndev.enclave.application.port.download.FileDownloaderPort
import com.browntowndev.enclave.application.port.download.ModelUrlProviderPort
import com.browntowndev.enclave.application.usecase.download.DownloadModelFilesUseCase
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadNotificationManager
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadProgressTracker
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadWorkKeys
import com.browntowndev.enclave.core.infrastructure.data.download.ModelDownloadWorker
import com.browntowndev.enclave.core.infrastructure.data.download.remote.DownloadHttpErrors
import com.browntowndev.enclave.core.infrastructure.data.sync.realWorkerParameters
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.domain.model.download.DownloadFileSpec
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import com.browntowndev.enclave.domain.model.download.ModelDownloadDir
import com.browntowndev.enclave.domain.model.download.ModelFileName
import com.browntowndev.enclave.domain.model.error.FileDownloadException
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@DisplayName("ModelDownloadWorker Tests")
@Tag("slow")
class ModelDownloadWorkerTest {
    /** Minimal [FileDownloaderPort] fake (ENC-28); set [failure] to fail downloads. */
    private class FakeFileDownloader : FileDownloaderPort {
        var failure: Throwable? = null
        var failuresByFilename: Map<String, Throwable> = emptyMap()

        override suspend fun downloadFile(
            config: FileDownloaderPort.FileDownloadConfig,
            downloadUrl: String,
            targetDir: ModelDownloadDir,
            existingBytes: Long,
            progressCallback: FileDownloaderPort.ProgressCallback?,
        ): FileDownloaderPort.DownloadResult {
            failuresByFilename[config.filename.raw]?.let { throw it }
            failure?.let { throw it }
            return FileDownloaderPort.DownloadResult(
                filePath = DownloadedModelPath("${targetDir.raw}/${config.filename.raw}"),
                bytesDownloaded = 0,
                totalBytes = config.expectedSizeBytes,
                isResumed = false,
            )
        }

        override suspend fun getServerFileSize(url: String): Long? = null

        override fun isDownloadCompleteOnDisk(
            targetDir: ModelDownloadDir,
            filename: ModelFileName,
            expectedSizeBytes: Long,
        ): Boolean = false

        override fun prepareResumeOffset(
            targetDir: ModelDownloadDir,
            filename: ModelFileName,
        ): Long = 0L

        override fun downloadedFileExists(
            targetDir: ModelDownloadDir,
            filename: ModelFileName,
        ): Boolean = false
    }

    /** Minimal [ModelUrlProviderPort] fake (ENC-28) returning canned URLs. */
    private class FakeModelUrlProvider : ModelUrlProviderPort {
        override fun getConfigUrl(): String = "https://example.com/config.json"

        override suspend fun getModelDownloadUrl(spec: DownloadFileSpec): String = "https://example.com/${spec.remoteFileName}"
    }

    /** Minimal [DownloadSpeedTrackerPort] fake (ENC-28) for the real progress tracker. */
    private class FakeDownloadSpeedTracker : DownloadSpeedTrackerPort {
        override fun calculateSpeedAndEta(
            filename: ModelFileName,
            bytesDownloaded: Long,
            totalSize: Long,
        ): Pair<Double, Long> = Pair(0.0, 0L)

        override fun calculateAggregateSpeedAndEta(
            totalBytesDownloaded: Long,
            totalSize: Long,
        ): Pair<Double, Long> = Pair(0.0, 0L)

        override fun clear(filename: ModelFileName) = Unit

        override fun clearAll() = Unit
    }

    private lateinit var context: Context
    private lateinit var logger: FakeLoggingPort
    private lateinit var telemetryEventPort: FakeTelemetryEventPort
    private lateinit var notificationManager: DownloadNotificationManager
    private lateinit var progressTracker: DownloadProgressTracker
    private lateinit var fileDownloader: FakeFileDownloader
    private lateinit var modelUrlProvider: ModelUrlProviderPort
    private lateinit var worker: ModelDownloadWorker

    @BeforeEach
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        logger = FakeLoggingPort()
        telemetryEventPort = FakeTelemetryEventPort()
        notificationManager =
            DownloadNotificationManager(
                context,
                context.getSystemService(NotificationManager::class.java),
            )
        progressTracker = DownloadProgressTracker(FakeDownloadSpeedTracker())
        fileDownloader = FakeFileDownloader()
        modelUrlProvider = FakeModelUrlProvider()

        worker = buildWorker()
    }

    private fun buildWorker(
        inputData: androidx.work.Data = androidx.work.Data.EMPTY,
        runAttemptCount: Int = 0,
    ): ModelDownloadWorker =
        TestListenableWorkerBuilder<ModelDownloadWorker>(context)
            .setInputData(inputData)
            .setRunAttemptCount(runAttemptCount)
            .setWorkerFactory(ModelDownloadWorkerFactory())
            .build()

    @Nested
    @DisplayName("Input Data Tests")
    inner class InputDataTests {
        @Test
        @DisplayName("Worker input data uses KEY_DOWNLOAD_FILES for structured file specs")
        fun inputData_usesKeyDownloadFiles() {
            val filesJson = """[{"remoteFileName":"test.gguf","localFileName":"test.gguf","sha256":"abc123","sizeInBytes":1000,"huggingFaceModelName":"test/model","source":"HUGGING_FACE","modelFileFormat":"GGUF"}]"""
            val inputWorker =
                buildWorker(
                    inputData =
                        workDataOf(
                            DownloadWorkKeys.KEY_DOWNLOAD_FILES to filesJson,
                            DownloadWorkKeys.KEY_SESSION_ID to "test-session-123",
                            DownloadWorkKeys.KEY_REQUEST_KIND to "INITIALIZE_MODELS",
                            DownloadWorkKeys.KEY_TARGET_MODEL_ID to "",
                        ),
                )

            val inputData = inputWorker.inputData
            assertNotNull(inputData.getString(DownloadWorkKeys.KEY_DOWNLOAD_FILES))
            assertNotNull(inputData.getString(DownloadWorkKeys.KEY_SESSION_ID))
        }

        @Test
        @DisplayName("Worker parameters run attempt count is accessible")
        fun runAttemptCount_isAccessible() {
            val retriedWorker = buildWorker(runAttemptCount = 3)
            assertEquals(3, retriedWorker.runAttemptCount)
            assertTrue(worker.runAttemptCount == 0)
        }
    }

    private fun buildDoWorkWorker(): ModelDownloadWorker {
        val filesJson =
            """[{"remoteFileName":"test.gguf","localFileName":"test.gguf","sha256":"abc123","sizeInBytes":1000,"huggingFaceModelName":"test/model","source":"HUGGING_FACE","modelFileFormat":"GGUF"}]"""
        return buildDoWorkWorker(filesJson)
    }

    private fun buildDoWorkWorker(filesJson: String): ModelDownloadWorker {
        val inputData =
            workDataOf(
                DownloadWorkKeys.KEY_DOWNLOAD_FILES to filesJson,
                DownloadWorkKeys.KEY_SESSION_ID to "test-session-123",
                DownloadWorkKeys.KEY_REQUEST_KIND to "INITIALIZE_MODELS",
                DownloadWorkKeys.KEY_TARGET_MODEL_ID to "",
            )
        return ModelDownloadWorker(
            context = context,
            params = realWorkerParameters(inputData = inputData),
            logger = logger,
            notificationManager = notificationManager,
            progressTracker = progressTracker,
            downloadModelFilesUseCase = DownloadModelFilesUseCase(fileDownloader, modelUrlProvider),
            emitOperationOutcomeUseCase = EmitOperationOutcomeUseCase(telemetryEventPort),
            clock = SystemClock(),
        )
    }

    @Nested
    @DisplayName("OperationOutcome emission Tests (ENC-834)")
    inner class TelemetryEmissionTests {
        @Test
        fun `success emits one SUCCESS operation outcome and records no exceptional failure`() =
            runTest {
                val result = buildDoWorkWorker().doWork()

                assertTrue(result is ListenableWorker.Result.Success)
                val outcome = telemetryEventPort.emittedOperationOutcomes.single()
                assertEquals("model.download", outcome.operationName)
                assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
                assertEquals(null, outcome.failureClass)
                assertEquals(null, outcome.errorType)
                assertEquals(0, outcome.retryAttempt)
                assertTrue(logger.exceptionalCalls.isEmpty())
            }

        @Test
        fun `retryable HTTP 503 emits EXPECTED outcome and records no exceptional failure`() =
            runTest {
                fileDownloader.failure = FileDownloadException("HTTP 503: Service Unavailable")

                val result = buildDoWorkWorker().doWork()

                assertTrue(result is ListenableWorker.Result.Retry)
                val outcome = telemetryEventPort.emittedOperationOutcomes.single()
                assertEquals("model.download", outcome.operationName)
                assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
                assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
                assertEquals(OperationErrorType.HTTP_5XX, outcome.errorType)
                assertEquals("http_5xx after 1 attempts", outcome.errorMessage)
                assertEquals(false, outcome.isTerminal)
                assertTrue(logger.exceptionalCalls.isEmpty())
            }

        @Test
        fun `terminal SHA-256 mismatch emits EXCEPTIONAL outcome and records exceptional failure exactly once`() =
            runTest {
                fileDownloader.failure = FileDownloadException(DownloadHttpErrors.SHA256_MISMATCH_MESSAGE)

                val result = buildDoWorkWorker().doWork()

                assertTrue(result is ListenableWorker.Result.Failure)
                val outcome = telemetryEventPort.emittedOperationOutcomes.single()
                assertEquals("model.download", outcome.operationName)
                assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
                assertEquals(FailureClassification.EXCEPTIONAL, outcome.failureClass)
                assertEquals(OperationErrorType.SHA256_MISMATCH, outcome.errorType)
                assertEquals("sha256_mismatch after 1 attempts", outcome.errorMessage)
                assertEquals(true, outcome.isTerminal)
                assertEquals(1, logger.exceptionalCalls.size)
                assertEquals("ModelDownloadWorker", logger.exceptionalCalls.single().tag)
                assertEquals("sha256_mismatch after 1 attempts", logger.exceptionalCalls.single().message)
            }

        @Test
        fun `terminal outcome is classified by the non-retryable failure not the first failed file`() =
            runTest {
                // First spec fails retryable (HTTP 503), second fails
                // non-retryable (SHA mismatch): the terminal outcome must
                // name the non-retryable failure that ended the run.
                fileDownloader.failuresByFilename =
                    mapOf(
                        "first.gguf" to FileDownloadException("HTTP 503: Service Unavailable"),
                        "second.gguf" to FileDownloadException(DownloadHttpErrors.SHA256_MISMATCH_MESSAGE),
                    )
                val filesJson =
                    """[{"remoteFileName":"first.gguf","localFileName":"first.gguf","sha256":"sha-first","sizeInBytes":1000,"huggingFaceModelName":"test/model","source":"HUGGING_FACE","modelFileFormat":"GGUF"},""" +
                        """{"remoteFileName":"second.gguf","localFileName":"second.gguf","sha256":"sha-second","sizeInBytes":1000,"huggingFaceModelName":"test/model","source":"HUGGING_FACE","modelFileFormat":"GGUF"}]"""

                val result = buildDoWorkWorker(filesJson).doWork()

                assertTrue(result is ListenableWorker.Result.Failure)
                val outcome = telemetryEventPort.emittedOperationOutcomes.single()
                assertEquals(FailureClassification.EXCEPTIONAL, outcome.failureClass)
                assertEquals(OperationErrorType.SHA256_MISMATCH, outcome.errorType)
                assertEquals("sha256_mismatch after 1 attempts", outcome.errorMessage)
                assertEquals(1, logger.exceptionalCalls.size)
                assertEquals("sha256_mismatch after 1 attempts", logger.exceptionalCalls.single().message)
            }

        @Test
        fun `cancellation propagates and emits no outcome or exceptional record`() =
            runTest {
                fileDownloader.failure = CancellationException("cancelled")

                var thrown: CancellationException? = null
                try {
                    buildDoWorkWorker().doWork()
                } catch (e: CancellationException) {
                    thrown = e
                }

                assertNotNull(thrown)
                assertTrue(telemetryEventPort.emittedOperationOutcomes.isEmpty())
                assertTrue(logger.exceptionalCalls.isEmpty())
            }
    }

    private inner class ModelDownloadWorkerFactory : androidx.work.WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker =
            ModelDownloadWorker(
                context = appContext,
                params = workerParameters,
                logger = logger,
                notificationManager = notificationManager,
                progressTracker = progressTracker,
                downloadModelFilesUseCase = DownloadModelFilesUseCase(fileDownloader, modelUrlProvider),
                emitOperationOutcomeUseCase = EmitOperationOutcomeUseCase(telemetryEventPort),
                clock = SystemClock(),
            )
    }
}
