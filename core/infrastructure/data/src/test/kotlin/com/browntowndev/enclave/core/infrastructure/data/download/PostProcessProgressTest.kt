package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.core.infrastructure.data.remote.download.FakeDownloadSessionState
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.download.DownloadKey
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * ENC-791 slice 4 spec tests for the WorkProgressParser copy of
 * `readPostProcessProgress` (the DownloadWorkChainObserver copy is pinned by
 * DownloadWorkChainObserverTest). Both copies share the same math: missing or
 * non-positive total reads null, extracted bytes are floored at zero, and the
 * ratio is clamped to 0..1.
 */
class PostProcessProgressTest {
    private fun finalizingUpdate(progress: DownloadProgressFields): com.browntowndev.enclave.domain.model.download.DownloadProgressUpdate? {
        val sessionManager = FakeDownloadSessionState()
        val sessionId = sessionManager.createNewSession()
        val outputData =
            DownloadProgressFields
                .builder()
                .putString(DownloadWorkKeys.KEY_SESSION_ID, sessionId)
                .build()
        return WorkProgressParser(sessionManager, TestClock(), FakeLoggingPort()).parse(
            ObservedDownloadWork(
                state = ObservedDownloadState.SUCCEEDED,
                tags = setOf(ModelDownloadWorker::class.java.name),
                outputData = outputData,
                progress = progress,
            ),
            currentDownloads = emptyList(),
        )
    }

    private fun progressFields(
        total: Long?,
        extracted: Long?,
    ): DownloadProgressFields {
        val builder = DownloadProgressFields.builder()
        if (total != null) builder.putLong(DownloadKey.POST_PROCESS_TOTAL.key, total)
        if (extracted != null) builder.putLong(DownloadKey.POST_PROCESS_BYTES.key, extracted)
        return builder.build()
    }

    @Test
    fun `post process progress is null when total is missing`() {
        val update = finalizingUpdate(progressFields(total = null, extracted = 50L))
        assertNull(update?.postProcessProgress)
        assertEquals(1.0f, update?.overallProgress)
    }

    @Test
    fun `post process progress is null when total is zero`() {
        val update = finalizingUpdate(progressFields(total = 0L, extracted = 50L))
        assertNull(update?.postProcessProgress)
    }

    @Test
    fun `post process progress is the extracted over total ratio`() {
        val update = finalizingUpdate(progressFields(total = 200L, extracted = 100L))
        assertEquals(0.5f, update?.postProcessProgress)
    }

    @Test
    fun `post process progress clamps over-extraction to one and negative extraction to zero`() {
        assertEquals(1.0f, finalizingUpdate(progressFields(total = 100L, extracted = 250L))?.postProcessProgress)
        assertEquals(0.0f, finalizingUpdate(progressFields(total = 100L, extracted = -5L))?.postProcessProgress)
    }
}
