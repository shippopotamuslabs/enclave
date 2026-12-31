@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for Firebase Firestore SDK types, which have no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import android.database.sqlite.SQLiteConstraintException
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveBoundaryException
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.QuerySnapshot
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34])
@Tag("slow")
class FirestoreSyncEntityReconcilerSourceTest {
    private fun snapshotOf(
        documents: List<DocumentSnapshot>,
        fromCache: Boolean = false,
    ): QuerySnapshot = firestoreQuerySnapshotOf(documents = documents, fromCache = fromCache)

    private fun document(
        id: String,
        data: Map<String, Any?>,
    ): DocumentSnapshot {
        val doc = mockk<DocumentSnapshot>(relaxed = true)
        every { doc.id } returns id
        every { doc.data } returns data
        every { doc.exists() } returns true
        every { doc.getString("_sync_device_id") } returns null
        return doc
    }

    private fun reconcilerWithSnapshots(
        snapshotsByPath: Map<String, QuerySnapshot>,
        localStore: FirestoreSyncLocalStore,
        telemetry: FakeTelemetry = FakeTelemetry(),
    ): FirestoreSyncEntityReconciler {
        val firestore = mockk<FirebaseFirestore>(relaxed = true)
        snapshotsByPath.forEach { (path, snapshot) ->
            every { firestore.collection(path) } returns firestoreCollectionOf(snapshot)
        }
        val adapter = mockk<EntitySyncAdapter<*>>(relaxed = true)
        return FirestoreSyncEntityReconciler(
            firestore = firestore,
            ctx = testSyncContext(),
            adapterLookup =
                snapshotsByPath.keys.associate { path -> path.substringAfterLast('/') to adapter },
            localStore = localStore,
            pendingSyncLookup = mockk(relaxed = true),
            telemetry = telemetry,
        )
    }

    @Test
    fun `reconciliation skips a doc that fails its foreign key and completes the remaining collections`() =
        runTest {
            val localStore = RecordingSyncLocalStore()
            localStore.upsertFailure = { collectionPath, _ ->
                if (collectionPath == "api_model_configs") {
                    SQLiteConstraintException("FOREIGN KEY constraint failed")
                } else {
                    null
                }
            }
            val reconciler =
                reconcilerWithSnapshots(
                    snapshotsByPath =
                        mapOf(
                            "users/user-1/api_credentials" to
                                snapshotOf(listOf(document("cred-1", mapOf("provider" to "OPENAI")))),
                            "users/user-1/api_model_configs" to
                                snapshotOf(
                                    listOf(
                                        document("orphan-config", mapOf("api_credentials_id" to "missing-cred")),
                                    ),
                                ),
                            "users/user-1/default_models" to
                                snapshotOf(listOf(document("default-1", emptyMap()))),
                        ),
                    localStore = localStore,
                )

            withRecordingDebugLog { logging ->
                val result = reconciler.reconcileFromCloudEntitySources("user-1")

                assertEquals(2, result.upsertsApplied)
                assertEquals(1, result.upsertsSkipped)
                assertEquals(
                    listOf("api_credentials" to "cred-1", "default_models" to "default-1"),
                    localStore.upsertCalls.map { it.collectionPath to it.entityId },
                )
                assertTrue(
                    logging.warningWithThrowableCalls.any { call ->
                        call.message.contains("api_model_configs") && call.message.contains("orphan-config")
                    },
                    "expected a skip warning naming the collection and doc, was ${logging.warningWithThrowableCalls}",
                )
            }
        }

    @Test
    fun `permanent sensitive boundary failure skips one doc with one sensitive_hydration outcome`() =
        runTest {
            val localStore = RecordingSyncLocalStore()
            localStore.upsertFailure = { collectionPath, _ ->
                if (collectionPath == "api_model_configs") {
                    SensitiveBoundaryException(
                        message = "Sensitive boundary failed for api_model_configs/bad-doc: decrypt failed",
                        errorCode = "decrypt_failed",
                        collectionPath = "api_model_configs",
                        field = "systemPrompt",
                    )
                } else {
                    null
                }
            }
            val telemetry = FakeTelemetry()
            val reconciler =
                reconcilerWithSnapshots(
                    snapshotsByPath =
                        mapOf(
                            "users/user-1/api_credentials" to
                                snapshotOf(listOf(document("cred-1", mapOf("provider" to "OPENAI")))),
                            "users/user-1/api_model_configs" to
                                snapshotOf(listOf(document("bad-doc", emptyMap()))),
                            "users/user-1/default_models" to
                                snapshotOf(listOf(document("default-1", emptyMap()))),
                        ),
                    localStore = localStore,
                    telemetry = telemetry,
                )

            val result = reconciler.reconcileFromCloudEntitySources("user-1")

            assertEquals(2, result.upsertsApplied)
            assertEquals(1, result.upsertsSkipped)
            val outcomes =
                telemetry.emittedOperationOutcomes.filter {
                    it.operationName == OperationName(OPERATION_SENSITIVE_HYDRATION)
                }
            assertEquals(1, outcomes.size, "outcomes=${telemetry.emittedOperationOutcomes}")
            assertEquals(1, telemetry.emittedOperationOutcomes.size)
        }

    @Test
    fun `legacy permanent sensitive boundary failure skips one doc with one outcome and continues`() =
        runTest {
            // Mirrors the event-applier legacy case: a markerless legacy doc
            // fails hydration permanently (legacy_envelope_format), the
            // reconciler skips it with one bounded outcome, and the
            // remaining collections still apply.
            val localStore = RecordingSyncLocalStore()
            localStore.upsertFailure = { collectionPath, entityId ->
                if (entityId == "legacy-doc") {
                    SensitiveBoundaryException(
                        message = "Sensitive boundary failed for $collectionPath/$entityId: field=systemPrompt present on legacy non-v2 doc",
                        errorCode = "legacy_envelope_format",
                        collectionPath = collectionPath,
                        field = "systemPrompt",
                    )
                } else {
                    null
                }
            }
            val telemetry = FakeTelemetry()
            val reconciler =
                reconcilerWithSnapshots(
                    snapshotsByPath =
                        mapOf(
                            "users/user-1/api_credentials" to
                                snapshotOf(listOf(document("cred-1", mapOf("provider" to "OPENAI")))),
                            "users/user-1/api_model_configs" to
                                snapshotOf(
                                    listOf(
                                        document(
                                            "legacy-doc",
                                            mapOf("system_prompt" to "PCENC:v1:aes-gcm:legacy-value"),
                                        ),
                                    ),
                                ),
                            "users/user-1/default_models" to
                                snapshotOf(listOf(document("default-1", emptyMap()))),
                        ),
                    localStore = localStore,
                    telemetry = telemetry,
                )

            val result = reconciler.reconcileFromCloudEntitySources("user-1")

            assertEquals(2, result.upsertsApplied)
            assertEquals(1, result.upsertsSkipped)
            val outcomes =
                telemetry.emittedOperationOutcomes.filter {
                    it.operationName == OperationName(OPERATION_SENSITIVE_HYDRATION)
                }
            assertEquals(1, outcomes.size, "outcomes=${telemetry.emittedOperationOutcomes}")
            assertEquals(1, telemetry.emittedOperationOutcomes.size)
        }

    @Test
    fun `reconciliation counts a handler-reported skip as skipped, not applied`() =
        runTest {
            val localStore = RecordingSyncLocalStore()
            localStore.upsertOutcome = { collectionPath, _ ->
                if (collectionPath == "api_model_configs") {
                    UpsertLocalOutcome.Skipped(
                        "ApiModelConfig orphan-config references missing ApiCredentials missing-cred",
                    )
                } else {
                    UpsertLocalOutcome.Applied
                }
            }
            val reconciler =
                reconcilerWithSnapshots(
                    snapshotsByPath =
                        mapOf(
                            "users/user-1/api_credentials" to
                                snapshotOf(listOf(document("cred-1", mapOf("provider" to "OPENAI")))),
                            "users/user-1/api_model_configs" to
                                snapshotOf(
                                    listOf(
                                        document("orphan-config", mapOf("api_credentials_id" to "missing-cred")),
                                    ),
                                ),
                            "users/user-1/default_models" to
                                snapshotOf(listOf(document("default-1", emptyMap()))),
                        ),
                    localStore = localStore,
                )

            withRecordingDebugLog { logging ->
                val result = reconciler.reconcileFromCloudEntitySources("user-1")

                assertEquals(2, result.upsertsApplied)
                assertEquals(1, result.upsertsSkipped)
                assertEquals(
                    listOf("api_credentials" to "cred-1", "default_models" to "default-1"),
                    localStore.upsertCalls.map { it.collectionPath to it.entityId },
                )
                assertTrue(
                    logging.warningCalls.any { (_, message) ->
                        message.contains("api_model_configs") &&
                            message.contains("orphan-config") &&
                            message.contains("missing ApiCredentials missing-cred")
                    },
                    "expected a skip warning naming the collection, doc, and reason, was ${logging.warningCalls}",
                )
            }
        }

    @Test
    fun `reconciliation records one exceptional failure for DecodeFailed and continues remaining collections`() =
        runTest {
            val localStore = RecordingSyncLocalStore()
            localStore.upsertOutcome = { collectionPath, _ ->
                if (collectionPath == "api_model_configs") {
                    UpsertLocalOutcome.DecodeFailed("failed to decode api_model_configs/bad-doc from Firestore")
                } else {
                    UpsertLocalOutcome.Applied
                }
            }
            val telemetry = FakeTelemetry()
            val reconciler =
                reconcilerWithSnapshots(
                    snapshotsByPath =
                        mapOf(
                            "users/user-1/api_credentials" to
                                snapshotOf(listOf(document("cred-1", mapOf("provider" to "OPENAI")))),
                            "users/user-1/api_model_configs" to
                                snapshotOf(listOf(document("bad-doc", emptyMap()))),
                            "users/user-1/default_models" to
                                snapshotOf(listOf(document("default-1", emptyMap()))),
                        ),
                    localStore = localStore,
                    telemetry = telemetry,
                )

            withRecordingDebugLog { logging ->
                val result = reconciler.reconcileFromCloudEntitySources("user-1")

                assertEquals(2, result.upsertsApplied)
                assertEquals(1, result.upsertsSkipped)
                assertEquals(1, telemetry.emittedEvents.size)
                val outcome = telemetry.emittedEvents.single() as OperationOutcome
                assertEquals(OperationName("sync.upsert.decode"), outcome.operationName)
                assertEquals(OperationErrorType.UNEXPECTED_FAILURE, outcome.errorType)
                assertEquals(true, outcome.isTerminal)
                assertTrue(logging.warningCalls.any { (_, msg) -> msg.contains("api_model_configs/bad-doc") })
            }
        }

    @Test
    fun `reconciliation propagates a non-constraint doc failure instead of skipping it`() =
        runTest {
            val localStore = RecordingSyncLocalStore()
            localStore.upsertFailure = { _, _ ->
                IllegalStateException("source document missing at apply")
            }
            val reconciler =
                reconcilerWithSnapshots(
                    snapshotsByPath =
                        mapOf(
                            "users/user-1/api_credentials" to
                                snapshotOf(listOf(document("cred-1", mapOf("provider" to "OPENAI")))),
                        ),
                    localStore = localStore,
                )

            val failure =
                runCatching { reconciler.reconcileFromCloudEntitySources("user-1") }.exceptionOrNull()

            assertTrue(failure is IllegalStateException, "expected propagation, was $failure")
            assertEquals("source document missing at apply", failure?.message)
        }

    @Test
    fun `cached reconciliation page aborts instead of inferring remote deletions`() =
        runTest {
            val localStore = RecordingSyncLocalStore()
            val reconciler =
                reconcilerWithSnapshots(
                    snapshotsByPath =
                        mapOf("users/user-1/chats" to snapshotOf(emptyList(), fromCache = true)),
                    localStore = localStore,
                )

            val failure =
                runCatching { reconciler.reconcileFromCloudEntitySources("user-1") }.exceptionOrNull()

            assertTrue(failure is IllegalStateException, "expected abort, was $failure")
            assertEquals(emptyList<Pair<String, String>>(), localStore.deleteCalls.toList())
        }
}
