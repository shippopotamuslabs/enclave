package com.browntowndev.enclave.core.infrastructure.data.telemetry

import androidx.work.Data
import androidx.work.ListenableWorker
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@DisplayName("WorkerResultKind.from")
class WorkerResultKindTest {
    @Test
    fun `success with output data classifies as SUCCESS`() {
        val data = Data.Builder().putString("key", "value").build()

        assertEquals(WorkerResultKind.SUCCESS, WorkerResultKind.from(ListenableWorker.Result.success(data)))
    }

    @Test
    fun `success with empty output data classifies as SUCCESS`() {
        assertEquals(WorkerResultKind.SUCCESS, WorkerResultKind.from(ListenableWorker.Result.success()))
    }

    @Test
    fun `retry classifies as RETRY`() {
        assertEquals(WorkerResultKind.RETRY, WorkerResultKind.from(ListenableWorker.Result.retry()))
    }

    @Test
    fun `failure without output data classifies as FAILURE`() {
        assertEquals(WorkerResultKind.FAILURE, WorkerResultKind.from(ListenableWorker.Result.failure()))
    }

    @Test
    fun `failure carrying the same output data as a success classifies as FAILURE`() {
        // The fall-through case: Success equality compares class plus
        // outputData, so a Failure never matches a rebuilt Success even
        // when the payload is identical.
        val data = Data.Builder().putString("key", "value").build()

        assertEquals(WorkerResultKind.FAILURE, WorkerResultKind.from(ListenableWorker.Result.failure(data)))
    }
}
