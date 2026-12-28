package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class FirestoreSyncFeedCallableClientTest {
    private val calledFunctions = mutableListOf<String>()
    private var callableFailure: Throwable = RuntimeException("unavailable")
    private val client =
        FirestoreSyncFeedCallableClient { name, _ ->
            calledFunctions += name
            throw callableFailure
        }

    @Test
    fun `permission denied stops further backfill calls`() =
        runTest {
            withRecordingDebugLog { logging ->
                callableFailure = FirestoreSyncFeedCallableClient.PermissionDenied(RuntimeException("permission denied"))

                assertNull(client.backfillIfNeeded("uid"))
                assertNull(client.backfillIfNeeded("uid"))

                assertEquals(listOf(FirestoreSyncFeedCallableClient.BACKFILL_CALLABLE), calledFunctions)
                assertTrue(logging.warningCalls.isNotEmpty())
            }
        }

    @Test
    fun `permission denied stops mark initialized calls too`() =
        runTest {
            callableFailure = FirestoreSyncFeedCallableClient.PermissionDenied(RuntimeException("permission denied"))

            assertNull(client.backfillIfNeeded("uid"))
            assertNull(client.markFeedInitializedIfNeeded("uid"))

            assertEquals(listOf(FirestoreSyncFeedCallableClient.BACKFILL_CALLABLE), calledFunctions)
        }

    @Test
    fun `transient failure keeps calling`() =
        runTest {
            assertNull(client.backfillIfNeeded("uid"))
            assertNull(client.backfillIfNeeded("uid"))

            val backfill = FirestoreSyncFeedCallableClient.BACKFILL_CALLABLE
            assertEquals(listOf(backfill, backfill), calledFunctions)
        }
}
