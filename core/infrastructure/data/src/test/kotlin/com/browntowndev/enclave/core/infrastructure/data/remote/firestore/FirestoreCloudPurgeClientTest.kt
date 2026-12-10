@file:Suppress("ForbiddenMockKInTests")
// MockK is retained only for Firebase Firestore CollectionReference/QuerySnapshot SDK types, which have no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.core.infrastructure.data.remote.createTestFirestoreDataSource
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.QuerySnapshot
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34])
@Tag("slow")
class FirestoreCloudPurgeClientTest {
    @Test
    fun `deleteUserAccount rejects signed-out caller without invoking callable`() =
        runTest {
            var callableInvoked = false
            val dataSource =
                createTestFirestoreDataSource(
                    firestore = mockk(relaxed = true),
                    userIdProvider = { null },
                    externalScope = TestScope(UnconfinedTestDispatcher()),
                    deleteAccountCallable = { callableInvoked = true },
                )

            val result = dataSource.deleteUserAccount()

            assertTrue(result.isFailure)
            assertFalse(callableInvoked)
        }

    @Test
    fun `deleteAllChatsFromCloud queries vision_analysis instead of message_vision_analysis`() =
        runTest {
            val firestore = mockk<FirebaseFirestore>(relaxed = true)
            val queriedCollections = mutableListOf<String>()
            val emptySnapshot = mockk<QuerySnapshot>(relaxed = true)
            every { emptySnapshot.documents } returns emptyList()
            every { firestore.collection(any()) } answers {
                queriedCollections += firstArg<String>()
                mockk<CollectionReference>(relaxed = true).apply {
                    every { limit(any()) } returns this
                    every { get() } returns Tasks.forResult(emptySnapshot)
                }
            }
            val dataSource =
                createTestFirestoreDataSource(
                    firestore = firestore,
                    userIdProvider = { "alice" },
                    externalScope = TestScope(UnconfinedTestDispatcher()),
                )

            val result = dataSource.deleteAllChatsFromCloud()

            assertTrue(result.isSuccess)
            assertTrue(queriedCollections.contains("users/alice/vision_analysis"))
            assertFalse(queriedCollections.contains("users/alice/message_vision_analysis"))
            assertEquals(9, queriedCollections.size)
        }
}
