package com.browntowndev.enclave.core.infrastructure.data.remote.telemetry

import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationContext
import com.browntowndev.enclave.core.infrastructure.data.FakeTelemetryEventDao
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.core.testing.FakeTelemetryCorrelationProvider
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException

class TelemetryUploadAdapterTest {
    private val nowMs = 1_700_000_000_000L
    private val clock =
        object : Clock {
            override fun currentTimeMillis(): Long = nowMs
        }
    private val cutoffMs = nowMs - STALE_RECORD_MAX_AGE_MS

    private class RecordingOtlpClient : TelemetryOtlpClient {
        val uploadedBatches = mutableListOf<List<TelemetryEventEntity>>()
        val droppedCalls = mutableListOf<Triple<Int, OutboxDropReason, Boolean>>()
        var nextDropResult: Result<Unit> = Result.success(Unit)
        var nextUploadResult: Result<Unit> = Result.success(Unit)

        override suspend fun uploadBatch(events: List<TelemetryEventEntity>): Result<Unit> {
            uploadedBatches += events
            return nextUploadResult
        }

        override suspend fun recordOutboxDropped(
            count: Int,
            reason: OutboxDropReason,
            refreshToken: Boolean,
        ): Result<Unit> {
            droppedCalls += Triple(count, reason, refreshToken)
            return nextDropResult
        }
    }

    private fun entity(
        id: String,
        timestampMs: Long,
    ): TelemetryEventEntity =
        TelemetryEventEntity(
            id = id,
            eventType = "INFERENCE_OUTCOME",
            timestampMs = timestampMs,
            severity = "INFO",
            payloadJson = "{}",
        )

    @Test
    fun `mixed batch drops stale rows with bounded counter and uploads fresh rows untouched`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val otlp = RecordingOtlpClient()
            val stale1 = entity("stale-1", cutoffMs - 1_000L)
            val stale2 = entity("stale-2", cutoffMs - 1L)
            val boundaryFresh = entity("boundary", cutoffMs)
            val fresh = entity("fresh-1", nowMs - 60_000L)
            dao.pendingUploadsQueue.addLast(listOf(stale1, stale2, boundaryFresh, fresh))
            dao.pendingUploadsQueue.addLast(emptyList())

            val result = TelemetryUploadAdapter(dao, otlp, clock).uploadPending()

            assertTrue(result.isSuccess)
            assertEquals(
                listOf(Triple(2, OutboxDropReason.STALE_PAST_LOKI_HORIZON, false)),
                otlp.droppedCalls,
            )
            assertEquals(listOf(listOf("stale-1", "stale-2")), dao.deleteByIdsCalls)
            assertEquals(listOf(listOf(boundaryFresh, fresh)), otlp.uploadedBatches)
            // Original timestamps are preserved (never re-stamped).
            assertEquals(cutoffMs, otlp.uploadedBatches.single()[0].timestampMs)
            assertEquals(nowMs - 60_000L, otlp.uploadedBatches.single()[1].timestampMs)
            assertEquals(listOf(listOf("boundary", "fresh-1")), dao.markUploadedCalls)
            assertEquals(1, dao.deleteUploadedCallCount)
        }

    @Test
    fun `all-stale batch emits drop counter, deletes rows, and never uploads log records`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val otlp = RecordingOtlpClient()
            val stale = entity("stale-only", cutoffMs - 10_000L)
            dao.pendingUploadsQueue.addLast(listOf(stale))
            dao.pendingUploadsQueue.addLast(emptyList())

            val result = TelemetryUploadAdapter(dao, otlp, clock).uploadPending()

            assertTrue(result.isSuccess)
            assertTrue(otlp.uploadedBatches.isEmpty())
            assertEquals(
                listOf(Triple(1, OutboxDropReason.STALE_PAST_LOKI_HORIZON, true)),
                otlp.droppedCalls,
            )
            assertEquals(listOf(listOf("stale-only")), dao.deleteByIdsCalls)
            assertTrue(dao.markUploadedCalls.isEmpty())
            assertEquals(0, dao.deleteUploadedCallCount)
        }

    @Test
    fun `all-fresh batch uploads normally without drop counter or deleteByIds`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val otlp = RecordingOtlpClient()
            val fresh = entity("fresh-only", nowMs - 5_000L)
            dao.pendingUploadsQueue.addLast(listOf(fresh))
            dao.pendingUploadsQueue.addLast(emptyList())

            val result = TelemetryUploadAdapter(dao, otlp, clock).uploadPending()

            assertTrue(result.isSuccess)
            assertTrue(otlp.droppedCalls.isEmpty())
            assertTrue(dao.deleteByIdsCalls.isEmpty())
            assertEquals(listOf(listOf(fresh)), otlp.uploadedBatches)
            assertEquals(listOf(listOf("fresh-only")), dao.markUploadedCalls)
            assertEquals(1, dao.deleteUploadedCallCount)
        }

    @Test
    fun `drop counter failure still purges stale rows and uploads fresh rows`() =
        runTest {
            withRecordingDebugLog { logging ->
                val dao = FakeTelemetryEventDao()
                val otlp = RecordingOtlpClient().apply { nextDropResult = Result.failure(IOException("meter unavailable")) }
                val stale = entity("stale-1", cutoffMs - 1L)
                val fresh = entity("fresh-1", nowMs - 1_000L)
                dao.pendingUploadsQueue.addLast(listOf(stale, fresh))
                dao.pendingUploadsQueue.addLast(emptyList())

                val result = TelemetryUploadAdapter(dao, otlp, clock).uploadPending()

                assertTrue(result.isSuccess)
                assertEquals(listOf(listOf("stale-1")), dao.deleteByIdsCalls)
                assertEquals(listOf(listOf(fresh)), otlp.uploadedBatches)
                assertTrue(logging.warningCalls.any { it.second.contains("Failed to record stale drop counter") })
            }
        }

    @Test
    fun `fresh rows are retained when the SDK is not registered`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val fresh = entity("fresh-retained", nowMs - 5_000L)
            dao.pendingUploadsQueue.addLast(listOf(fresh))
            // Real emitter with default (global) providers: no SDK is
            // registered in this JVM, so the upload must fail and the
            // adapter must retain the row instead of marking it uploaded.
            val emitter =
                OtelTelemetryEmitter(
                    tokenCache = FirebaseIdTokenCache(FirebaseIdTokenProvider { "cached-token" }),
                    correlationProvider =
                        FakeTelemetryCorrelationProvider(
                            TelemetryCorrelationContext(
                                sessionId = "session-test-1",
                                installIdHash = "install-hash-test-1",
                                appVersion = "1.2.3-test",
                            ),
                        ),
                )
            val otlp = TelemetryOtlpClientImpl(emitter)

            val result = TelemetryUploadAdapter(dao, otlp, clock).uploadPending()

            assertTrue(result.isFailure)
            assertTrue(dao.markUploadedCalls.isEmpty())
            assertEquals(0, dao.deleteUploadedCallCount)
            assertTrue(dao.deleteByIdsCalls.isEmpty())
        }

    @Test
    fun `drains multiple stale pages before uploading fresh page`() =
        runTest {
            val dao = FakeTelemetryEventDao()
            val otlp = RecordingOtlpClient()
            val page1 = (1..100).map { i -> entity("stale-p1-$i", cutoffMs - 1_000_000L + i) }
            val page2 = listOf(entity("stale-p2-1", cutoffMs - 1L), entity("fresh-p2-1", nowMs - 1_000L))
            dao.pendingUploadsQueue.addLast(page1)
            dao.pendingUploadsQueue.addLast(page2)
            dao.pendingUploadsQueue.addLast(emptyList())

            val result = TelemetryUploadAdapter(dao, otlp, clock).uploadPending()

            assertTrue(result.isSuccess)
            assertEquals(
                listOf(
                    Triple(100, OutboxDropReason.STALE_PAST_LOKI_HORIZON, true),
                    Triple(1, OutboxDropReason.STALE_PAST_LOKI_HORIZON, false),
                ),
                otlp.droppedCalls,
            )
            assertEquals(2, dao.deleteByIdsCalls.size)
            assertEquals(100, dao.deleteByIdsCalls[0].size)
            assertEquals(listOf("stale-p2-1"), dao.deleteByIdsCalls[1])
            assertEquals(listOf(listOf(page2[1])), otlp.uploadedBatches)
        }
}
