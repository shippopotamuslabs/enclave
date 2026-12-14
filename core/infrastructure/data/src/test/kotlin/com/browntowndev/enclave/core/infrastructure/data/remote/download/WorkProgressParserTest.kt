package com.browntowndev.enclave.core.infrastructure.data.remote.download

import com.browntowndev.enclave.core.infrastructure.data.download.DownloadFinalizeWorker
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadProgressFields
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadWorkKeys
import com.browntowndev.enclave.core.infrastructure.data.download.ModelDownloadWorker
import com.browntowndev.enclave.core.infrastructure.data.download.ObservedDownloadState
import com.browntowndev.enclave.core.infrastructure.data.download.ObservedDownloadWork
import com.browntowndev.enclave.core.infrastructure.data.download.WorkProgressParser
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.download.DownloadKey
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.FileProgress
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * Unit tests for WorkProgressParser.
 * Tests parsing of file progress strings including sha256 extraction and role re-mapping.
 *
 * Session staleness uses [FakeDownloadSessionState], the same rule as
 * [com.browntowndev.enclave.core.infrastructure.data.download.DownloadSessionManager.isSessionStale].
 */
@Tag("slow")
class WorkProgressParserTest {
    private lateinit var sessionManager: FakeDownloadSessionState
    private lateinit var testClock: TestClock
    private lateinit var parser: WorkProgressParser

    @BeforeEach
    fun setup() {
        sessionManager = FakeDownloadSessionState()
        testClock = TestClock()
        parser = WorkProgressParser(sessionManager, testClock, FakeLoggingPort())
    }

    private fun workInfo(
        state: ObservedDownloadState,
        tags: Set<String> = emptySet(),
        outputData: DownloadProgressFields = DownloadProgressFields.EMPTY,
        progress: DownloadProgressFields = DownloadProgressFields.EMPTY,
        requiresUnmeteredNetwork: Boolean = false,
    ): ObservedDownloadWork =
        ObservedDownloadWork(
            state = state,
            tags = tags,
            outputData = outputData,
            progress = progress,
            requiresUnmeteredNetwork = requiresUnmeteredNetwork,
        )

    private fun progressData(
        overallProgress: Float,
        modelsComplete: Int,
        modelsTotal: Int,
        speedMbps: Double,
        etaSeconds: Long,
        filesProgress: Array<String?>?,
    ): DownloadProgressFields {
        val builder =
            DownloadProgressFields
                .builder()
                .putFloat(DownloadKey.OVERALL_PROGRESS.key, overallProgress)
                .putInt(DownloadKey.MODELS_COMPLETE.key, modelsComplete)
                .putInt(DownloadKey.MODELS_TOTAL.key, modelsTotal)
                .putDouble(DownloadKey.SPEED_MBPS.key, speedMbps)
                .putLong(DownloadKey.ETA_SECONDS.key, etaSeconds)
        if (filesProgress != null) {
            builder.putStringArray(DownloadKey.FILES_PROGRESS.key, filesProgress)
        }
        return builder.build()
    }

    private fun outputFields(vararg pairs: Pair<String, String>): DownloadProgressFields {
        val builder = DownloadProgressFields.builder()
        pairs.forEach { (key, value) -> builder.putString(key, value) }
        return builder.build()
    }

    @Test
    fun `parseFileProgress parses sha256 from new format with 6 parts`() {
        // Given - progress string with sha256 (6 parts)
        // Format: filename|bytesDownloaded|totalBytes|status|speedMBs|sha256
        val progressString = "vision.litertlm|50000000|100000000|DOWNLOADING|12.5|abc123sha"

        // When
        val result = parser.parseFileProgress(progressString)

        // Then
        val safeResult = requireNotNull(result)
        assertEquals("vision.litertlm", safeResult.filename)
        assertEquals("abc123sha", safeResult.sha256)
        assertEquals(50_000_000L, safeResult.bytesDownloaded)
        assertEquals(100_000_000L, safeResult.totalBytes)
        assertEquals(FileStatus.DOWNLOADING, safeResult.status)
        assertEquals(12.5, safeResult.speedMBs)
    }

    @Test
    fun `parseFileProgress returns null for invalid format`() {
        // Given - invalid format (less than 6 parts)
        val progressString = "vision.litertlm|50000000"

        // When
        val result = parser.parseFileProgress(progressString)

        // Then
        assertNull(result)
    }

    @Test
    fun `parseFileProgress handles empty string gracefully`() {
        // Given - empty string
        val progressString = ""

        // When
        val result = parser.parseFileProgress(progressString)

        // Then
        assertNull(result)
    }

    @Test
    fun `parseFileProgress handles valid status values`() {
        // Given - different status values
        val queuedString = "vision.litertlm|0|100000000|QUEUED|0.0|sha1"
        val downloadingString = "main.litertlm|50000000|100000000|DOWNLOADING|10.0|sha2"
        val completeString = "draft.litertlm|100000000|100000000|COMPLETE|0.0|sha3"
        val failedString = "fast.litertlm|30000000|100000000|FAILED|5.0|sha4"

        // Then - all should parse correctly
        assertEquals(FileStatus.QUEUED, parser.parseFileProgress(queuedString)?.status)
        assertEquals(FileStatus.DOWNLOADING, parser.parseFileProgress(downloadingString)?.status)
        assertEquals(FileStatus.COMPLETE, parser.parseFileProgress(completeString)?.status)
        assertEquals(FileStatus.FAILED, parser.parseFileProgress(failedString)?.status)
    }

    @Test
    fun `parseRunning merges modelTypes from currentDownloads using sha256`() {
        // Given - current downloads with multi-type model (DRAFT + VISION)
        val multiTypeDownload =
            FileProgress(
                filename = "vision.litertlm",
                sha256 = "abc123sha",
                modelTypes = listOf(ModelType.DRAFT_ONE, ModelType.VISION),
                bytesDownloaded = 0,
                totalBytes = 100_000_000,
                status = FileStatus.QUEUED,
                speedMBs = null,
            )
        val currentDownloads = listOf(multiTypeDownload)

        // And - WorkInfo with progress for "vision.litertlm" (carrying the sha256)
        val workInfo =
            workInfo(
                state = ObservedDownloadState.RUNNING,
                progress =
                    progressData(
                        overallProgress = 0.5f,
                        modelsComplete = 1,
                        modelsTotal = 2,
                        speedMbps = 10.0,
                        etaSeconds = 100L,
                        filesProgress =
                            arrayOf(
                                "vision.litertlm|50000000|100000000|DOWNLOADING|10.0|abc123sha",
                            ),
                    ),
            )

        // When
        val result = parser.parse(workInfo, currentDownloads)

        // Then - the result should have roles re-mapped from currentDownloads
        assertNotNull(result)
        assertNotNull(result!!.currentDownloads)

        val visionFileProgress = result.currentDownloads!!.find { it.sha256 == "abc123sha" }
        assertNotNull(visionFileProgress)

        assertTrue(visionFileProgress!!.modelTypes.contains(ModelType.DRAFT_ONE))
        assertTrue(visionFileProgress.modelTypes.contains(ModelType.VISION))
        assertEquals(2, visionFileProgress.modelTypes.size)
    }

    @Test
    fun `parseSucceeded returns ready status when work succeeds`() {
        // Given: WorkInfo with SUCCEEDED state, carrying the current (non-stale) session
        val sessionId = sessionManager.createNewSession()
        val workInfo =
            workInfo(
                state = ObservedDownloadState.SUCCEEDED,
                outputData = outputFields(DownloadWorkKeys.KEY_SESSION_ID to sessionId),
            )

        val currentDownloads =
            listOf(
                FileProgress(
                    filename = "main.litertlm",
                    sha256 = "sha2",
                    modelTypes = listOf(ModelType.MAIN),
                    bytesDownloaded = 1000000L,
                    totalBytes = 1000000L,
                    status = FileStatus.COMPLETE,
                    speedMBs = null,
                ),
            )

        // When: Parse
        val result = parser.parse(workInfo, currentDownloads)

        // Then: Return READY status with clearSession=true
        assertNotNull(result)
        assertEquals(DownloadStatus.READY, result!!.status)
    }

    @Test
    fun `parseFailed returns error with message`() {
        // Given: WorkInfo with FAILED state, carrying the current (non-stale) session
        val sessionId = sessionManager.createNewSession()
        val workInfo =
            workInfo(
                state = ObservedDownloadState.FAILED,
                outputData =
                    outputFields(
                        DownloadWorkKeys.KEY_SESSION_ID to sessionId,
                        DownloadWorkKeys.KEY_ERROR_MESSAGE to "Network error",
                    ),
            )

        // When: Parse
        val result = parser.parse(workInfo, emptyList())

        // Then: Return ERROR status with errorMessage
        assertNotNull(result)
        assertEquals(DownloadStatus.ERROR, result!!.status)
        assertEquals("Network error", result.errorMessage)
    }

    @Test
    fun `parse returns paused status for CANCELLED`() {
        val sessionId = sessionManager.createNewSession()
        val workInfo =
            workInfo(
                state = ObservedDownloadState.CANCELLED,
                outputData = outputFields(DownloadWorkKeys.KEY_SESSION_ID to sessionId),
            )

        val result = parser.parse(workInfo, emptyList())

        assertNotNull(result)
        assertEquals(DownloadStatus.PAUSED, result!!.status)
    }

    @Test
    fun `parse returns null for BLOCKED state (chain dependency, not a network issue)`() {
        // BLOCKED = chain prerequisite not satisfied (finalizer waiting on downloader).
        // This must NOT surface as WIFI_BLOCKED — it would incorrectly freeze the UI.
        val workInfo =
            workInfo(
                state = ObservedDownloadState.BLOCKED,
                tags = setOf(DownloadFinalizeWorker::class.java.name),
            )

        val result = parser.parse(workInfo, emptyList())

        assertNull(result)
    }

    @Test
    fun `parse returns CHECKING for ENQUEUED downloader within debounce window`() {
        val workInfo =
            workInfo(
                state = ObservedDownloadState.ENQUEUED,
                tags = setOf(ModelDownloadWorker::class.java.name),
                requiresUnmeteredNetwork = true,
            )
        testClock.setTime(1_000L)

        val result = parser.parse(workInfo, emptyList())

        assertNotNull(result)
        assertEquals(DownloadStatus.CHECKING, result!!.status)
    }

    @Test
    fun `parse returns ERROR for ENQUEUED downloader when a current file is FAILED`() {
        // Given: WorkManager re-enqueued the work for retry backoff after attempt 1
        // marked the file FAILED. ENQUEUED must not clear the ERROR state, or the
        // Retry action disappears between attempts (ENC-835).
        val workInfo =
            workInfo(
                state = ObservedDownloadState.ENQUEUED,
                tags = setOf(ModelDownloadWorker::class.java.name),
                requiresUnmeteredNetwork = true,
            )
        val currentDownloads =
            listOf(
                FileProgress(
                    filename = "juggernaut_qnn2.28_8gen3.zip",
                    sha256 = "sha-juggernaut",
                    modelTypes = listOf(ModelType.IMAGE_EDIT),
                    bytesDownloaded = 100L,
                    totalBytes = 200L,
                    status = FileStatus.FAILED,
                    speedMBs = null,
                ),
            )
        testClock.setTime(10_000L)

        val result = parser.parse(workInfo, currentDownloads)

        assertNotNull(result)
        assertEquals(DownloadStatus.ERROR, result!!.status)
        assertEquals("Failed to download juggernaut_qnn2.28_8gen3.zip", result.errorMessage)
        assertEquals(currentDownloads, result.currentDownloads)
    }

    @Test
    fun `parseRunning with null FILES_PROGRESS preserves ERROR when a current file is FAILED`() {
        // Given: RUNNING (retry attempt starting) without per-file progress data,
        // while the preserved file list still carries a FAILED file (ENC-835).
        val workInfo =
            workInfo(
                state = ObservedDownloadState.RUNNING,
                progress =
                    progressData(
                        overallProgress = 0.0f,
                        modelsComplete = 0,
                        modelsTotal = 1,
                        speedMbps = 0.0,
                        etaSeconds = -1L,
                        filesProgress = null,
                    ),
            )
        val currentDownloads =
            listOf(
                FileProgress(
                    filename = "juggernaut_qnn2.28_8gen3.zip",
                    sha256 = "sha-juggernaut",
                    modelTypes = listOf(ModelType.IMAGE_EDIT),
                    bytesDownloaded = 100L,
                    totalBytes = 200L,
                    status = FileStatus.FAILED,
                    speedMBs = null,
                ),
            )

        val result = parser.parse(workInfo, currentDownloads)

        assertNotNull(result)
        assertEquals(DownloadStatus.ERROR, result!!.status)
        assertEquals("Failed to download juggernaut_qnn2.28_8gen3.zip", result.errorMessage)
        assertEquals(currentDownloads, result.currentDownloads)
    }

    @Test
    fun `parse returns WIFI_BLOCKED for ENQUEUED downloader after debounce with UNMETERED constraint`() {
        val workInfo =
            workInfo(
                state = ObservedDownloadState.ENQUEUED,
                tags = setOf(ModelDownloadWorker::class.java.name),
                requiresUnmeteredNetwork = true,
            )
        // First call sets firstEnqueuedTime = 0
        testClock.setTime(0L)
        parser.parse(workInfo, emptyList())

        // Second call is 6s later — past the 5s threshold
        testClock.setTime(6_000L)
        val result = parser.parse(workInfo, emptyList())

        assertNotNull(result)
        assertEquals(DownloadStatus.WIFI_BLOCKED, result!!.status)
        assertEquals(true, result.waitingForUnmeteredNetwork)
    }

    @Test
    fun `parse returns CHECKING for ENQUEUED downloader after debounce but with CONNECTED constraint`() {
        // Constraint is CONNECTED (not UNMETERED), so WIFI_BLOCKED should never fire
        val workInfo =
            workInfo(
                state = ObservedDownloadState.ENQUEUED,
                tags = setOf(ModelDownloadWorker::class.java.name),
                requiresUnmeteredNetwork = false,
            )
        testClock.setTime(0L)
        parser.parse(workInfo, emptyList())
        testClock.setTime(10_000L)

        val result = parser.parse(workInfo, emptyList())

        assertNotNull(result)
        assertEquals(DownloadStatus.CHECKING, result!!.status)
    }

    @Test
    fun `parse resets debounce timer when state transitions away from ENQUEUED`() {
        val enqueuedWorkInfo =
            workInfo(
                state = ObservedDownloadState.ENQUEUED,
                tags = setOf(ModelDownloadWorker::class.java.name),
                requiresUnmeteredNetwork = true,
            )
        val runningWorkInfo =
            workInfo(
                state = ObservedDownloadState.RUNNING,
                tags = setOf(ModelDownloadWorker::class.java.name),
                progress =
                    progressData(
                        overallProgress = 0f,
                        modelsComplete = 0,
                        modelsTotal = 0,
                        speedMbps = 0.0,
                        etaSeconds = -1L,
                        filesProgress = null,
                    ),
            )
        testClock.setTime(0L)
        parser.parse(enqueuedWorkInfo, emptyList()) // sets firstEnqueuedTime = 0

        parser.parse(runningWorkInfo, emptyList()) // state != ENQUEUED → resets timer

        // Enqueued again: timer starts fresh from 1s
        testClock.setTime(1_000L)
        val result = parser.parse(enqueuedWorkInfo, emptyList())

        assertNotNull(result)
        assertEquals(DownloadStatus.CHECKING, result!!.status) // < 5s threshold
    }

    @Test
    fun `parseRunning with null FILES_PROGRESS returns null currentDownloads`() {
        // Given: WorkInfo in RUNNING state where FILES_PROGRESS key is not set
        // This happens when the worker reports aggregate progress without per-file data
        val workInfo =
            workInfo(
                state = ObservedDownloadState.RUNNING,
                progress =
                    progressData(
                        overallProgress = 0.3f,
                        modelsComplete = 0,
                        modelsTotal = 1,
                        speedMbps = 5.0,
                        etaSeconds = 60L,
                        filesProgress = null,
                    ),
            )

        val currentDownloads =
            listOf(
                FileProgress(
                    filename = "model.gguf",
                    sha256 = "sha1",
                    modelTypes = listOf(ModelType.MAIN),
                    bytesDownloaded = 500_000L,
                    totalBytes = 1_000_000L,
                    status = FileStatus.DOWNLOADING,
                    speedMBs = 5.0,
                ),
            )

        // When: Parse
        val result = parser.parse(workInfo, currentDownloads)

        // Then: Returns update with null currentDownloads so state manager preserves existing list
        assertNotNull(result)
        assertEquals(DownloadStatus.DOWNLOADING, result!!.status)
        assertNull(result.currentDownloads, "currentDownloads should be null when FILES_PROGRESS is not set")
        assertEquals(0.3f, result.overallProgress)
    }

    @Test
    fun `parseRunning with FILES_PROGRESS set returns parsed currentDownloads`() {
        // Given: WorkInfo in RUNNING state with FILES_PROGRESS set
        val workInfo =
            workInfo(
                state = ObservedDownloadState.RUNNING,
                progress =
                    progressData(
                        overallProgress = 0.5f,
                        modelsComplete = 1,
                        modelsTotal = 1,
                        speedMbps = 12.0,
                        etaSeconds = 120L,
                        filesProgress =
                            arrayOf(
                                "model.gguf|1000000|1000000|COMPLETE|0.0|sha1",
                            ),
                    ),
            )

        val currentDownloads =
            listOf(
                FileProgress(
                    filename = "model.gguf",
                    sha256 = "sha1",
                    modelTypes = listOf(ModelType.MAIN),
                    bytesDownloaded = 500_000L,
                    totalBytes = 1_000_000L,
                    status = FileStatus.DOWNLOADING,
                    speedMBs = 12.0,
                ),
            )

        // When: Parse
        val result = parser.parse(workInfo, currentDownloads)

        // Then: Returns update with parsed file progress from worker
        assertNotNull(result)
        assertEquals(DownloadStatus.DOWNLOADING, result!!.status)
        assertNotNull(result.currentDownloads)
        assertEquals(1, result.currentDownloads!!.size)
        assertEquals(FileStatus.COMPLETE, result.currentDownloads!![0].status)
        assertEquals(1_000_000L, result.currentDownloads!![0].bytesDownloaded)
    }

    @Test
    fun `parseRunning with failed file returns error status and message`() {
        val workInfo =
            workInfo(
                state = ObservedDownloadState.RUNNING,
                progress =
                    progressData(
                        overallProgress = 0f,
                        modelsComplete = 0,
                        modelsTotal = 1,
                        speedMbps = 0.0,
                        etaSeconds = -1L,
                        filesProgress =
                            arrayOf(
                                "realvis_xl_v5_dmd2.gguf|0|3504485672|FAILED|0.0|sha-sdxl",
                            ),
                    ),
            )

        val currentDownloads =
            listOf(
                FileProgress(
                    filename = "realvis_xl_v5_dmd2.gguf",
                    sha256 = "sha-sdxl",
                    modelTypes = listOf(ModelType.IMAGE_GENERATION),
                    bytesDownloaded = 0L,
                    totalBytes = 3_504_485_672L,
                    status = FileStatus.QUEUED,
                ),
            )

        val result = parser.parse(workInfo, currentDownloads)

        assertNotNull(result)
        assertEquals(DownloadStatus.ERROR, result!!.status)
        assertEquals("Failed to download realvis_xl_v5_dmd2.gguf", result.errorMessage)
        assertEquals(FileStatus.FAILED, result.currentDownloads!!.single().status)
    }

    @Test
    fun `parseRunning with empty FILES_PROGRESS returns empty currentDownloads`() {
        // Given: WorkInfo in RUNNING state with empty FILES_PROGRESS array
        val workInfo =
            workInfo(
                state = ObservedDownloadState.RUNNING,
                progress =
                    progressData(
                        overallProgress = 0f,
                        modelsComplete = 0,
                        modelsTotal = 0,
                        speedMbps = 0.0,
                        etaSeconds = -1L,
                        filesProgress = emptyArray(),
                    ),
            )

        // When: Parse
        val result = parser.parse(workInfo, emptyList())

        // Then: Returns update with empty (non-null) currentDownloads
        assertNotNull(result)
        assertNotNull(result!!.currentDownloads)
        assertEquals(0, result.currentDownloads!!.size)
    }
}
