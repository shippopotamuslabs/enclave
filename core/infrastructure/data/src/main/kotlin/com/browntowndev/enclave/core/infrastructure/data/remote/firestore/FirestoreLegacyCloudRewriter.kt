package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.application.port.content.LEGACY_REWRITE_DOC_OPERATION
import com.browntowndev.enclave.application.port.content.LegacyCloudDocRewritePort
import com.browntowndev.enclave.application.port.content.LegacyDocRewriteOutcome
import com.browntowndev.enclave.application.port.content.UserContentEncryptItem
import com.browntowndev.enclave.application.port.content.UserContentPort
import com.browntowndev.enclave.application.port.content.UserContentTarget
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.emitFailureOutcomeSafely
import com.browntowndev.enclave.core.infrastructure.data.remote.FIRESTORE_ENVELOPE_FORMAT_FIELD
import com.browntowndev.enclave.core.infrastructure.data.remote.FIRESTORE_ENVELOPE_FORMAT_V2
import com.browntowndev.enclave.core.infrastructure.data.remote.FirestoreSensitiveFieldRefMapping
import com.browntowndev.enclave.core.infrastructure.data.remote.FirestoreSensitiveFieldRepairer
import com.browntowndev.enclave.core.infrastructure.data.remote.isServerEnvelopeDoc
import com.browntowndev.enclave.core.infrastructure.data.remote.serverFieldHashKey
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveBoundaryException
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveFieldCatalog
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.boundedErrorCode
import com.browntowndev.enclave.core.infrastructure.data.sync.syncOperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.util.Base64
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/** Suffix of every per-field server content-hash doc key (see serverFieldHashKey). */
private const val HASH_KEY_SUFFIX: String = "ContentHashSha3Hex"

/**
 * Firestore scan/update for the ENC-1389 startup legacy rewrite: pages
 * every catalog collection under `users/{uid}/` (server-confirmed pages,
 * [PAGE_SIZE] at a time), and converts each markerless doc that still
 * carries catalog fields in place. Conversion reuses the sync path's
 * outbound builder ([FirestoreSensitiveFieldRepairer.encryptOutbound]),
 * which decrypts legacy device-key values locally and re-encrypts through
 * `UserContentPort.encryptBatch`; the merge-set update then stamps the v2
 * marker and deletes each stale v1 snake key EXCEPT where snake ==
 * serverField and a fresh server envelope owns that shared key (mirrors
 * the ENC-1387 tombstone rule; a cleared shared field with no fresh hash
 * deletes the shared key instead, see rewriteDoc). Docs that already
 * carry the marker are skipped, so a crash between `encryptBatch` and the
 * doc update re-runs safely: a partially converted doc (server envelope
 * plus hash at a shared key from the crashed run) keeps its stored
 * envelope instead of re-encrypting it. The one v2 exception is the
 * api_credentials Blob repair pass (repairApiKeyBlobDoc). Per-doc and
 * per-collection scan failures are contained, emitted as bounded
 * outcomes, and the doc stays legacy for the next startup run.
 */
@Singleton
// ENC-943 (LongParameterList, 8 params): Hilt DI constructor: distinct ports plus telemetry/clock for bounded per-doc outcomes; grouping rejected: a holder would hide the injected graph from its provision site.
@Suppress("LongParameterList")
class FirestoreLegacyCloudRewriter
    @Inject
    constructor(
        private val firestoreProvider: Provider<FirebaseFirestore>,
        private val catalog: SensitiveFieldCatalog,
        private val repairer: FirestoreSensitiveFieldRepairer,
        private val healer: SensitivePersistenceSelfHealer,
        private val localEncryption: LocalDataEncryptionService,
        private val userContentPort: UserContentPort,
        private val telemetry: Telemetry,
        private val clock: Clock,
    ) : LegacyCloudDocRewritePort {
        private val firestore: FirebaseFirestore
            get() = firestoreProvider.get()

        override suspend fun rewriteLegacyDocs(
            uid: String,
            maxDocs: Int,
        ): LegacyDocRewriteOutcome {
            val budget = RewriteBudget(maxDocs)
            for (collectionPath in catalog.firestoreCollections().sorted()) {
                if (budget.atLimit) break
                try {
                    rewriteCollection(uid, collectionPath, budget)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Scan failure for this collection: zero rewritten here,
                    // first failure recorded, later collections still run.
                    budget.recordFailure(
                        (e as? SensitiveBoundaryException)?.errorType() ?: e.syncOperationErrorType(),
                    )
                }
            }
            return LegacyDocRewriteOutcome(
                rewrittenDocs = budget.rewritten,
                failedDocs = budget.failed,
                reachedCap = budget.rewrittenCapReached,
                firstFailureErrorType = budget.firstFailureErrorType,
            )
        }

        private suspend fun rewriteCollection(
            uid: String,
            collectionPath: String,
            budget: RewriteBudget,
        ) {
            val fields = catalog.firestoreFields(collectionPath)
            paginateCollection(uid, collectionPath, budget) { document ->
                rewriteDocumentIfLegacy(uid, collectionPath, fields, budget, document)
            }
        }

        private suspend fun rewriteDocumentIfLegacy(
            uid: String,
            collectionPath: String,
            fields: Set<String>,
            budget: RewriteBudget,
            document: DocumentSnapshot,
        ) {
            if (budget.atLimit) return
            val data = document.data ?: return
            if (isServerEnvelopeDoc(data)) {
                // V2 docs are skipped except the narrow api_credentials
                // Blob repair: a Blob (or hash-less) encrypted_api_key
                // fails hydration permanently until repaired.
                if (needsApiKeyBlobRepair(collectionPath, data)) {
                    attemptDoc(budget) {
                        repairApiKeyBlobDoc(uid, collectionPath, document.id, data)
                    }
                }
                return
            }
            if (fields.none { data[it] != null }) return
            attemptDoc(budget) {
                rewriteDoc(uid, collectionPath, fields, document.id, data)
            }
        }

        /** One contained rewrite attempt: success counts rewritten, failure counts failed + first-failure + bounded telemetry. */
        private suspend fun attemptDoc(
            budget: RewriteBudget,
            action: suspend () -> Unit,
        ) {
            if (budget.atLimit) return
            budget.attempts += 1
            try {
                action()
                budget.rewritten += 1
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                budget.failed += 1
                val mapped =
                    (e as? SensitiveBoundaryException)?.errorType() ?: e.syncOperationErrorType()
                budget.recordFailure(mapped)
                // emitFailureOutcomeSafely accepts every OperationErrorType
                // (including EXCEPTIONAL-class UNKNOWN), so the mapped type
                // records as-is; emission must never break doc containment.
                try {
                    telemetry.emitFailureOutcomeSafely(
                        operationName = LEGACY_REWRITE_DOC_OPERATION,
                        errorType = mapped,
                        isTerminal = false,
                        timestampMs = clock.currentTimeMillis(),
                        onFailure = {},
                    )
                } catch (emissionFailure: CancellationException) {
                    throw emissionFailure
                } catch (_: Exception) {
                    // Telemetry emission degrades to the local count only.
                }
            }
        }

        private suspend fun rewriteDoc(
            uid: String,
            collectionPath: String,
            fields: Set<String>,
            entityId: String,
            data: Map<String, Any?>,
        ) {
            val prepared = data.toMutableMap()
            // The api_credentials key Blob (device-key bytes copied verbatim
            // by the pre-ENC-1389 handler) becomes its base64url text so the
            // shared outbound builder seals it like every other catalog
            // field; no device-key decrypt runs for this conversion. Local
            // Room reads are unchanged because hydration reverses the
            // encoding byte-for-byte.
            val keyBytes =
                when (val raw = prepared[API_KEY_SNAKE_FIELD]) {
                    is Blob -> raw.toBytes()
                    is ByteArray -> raw
                    else -> null
                }
            if (keyBytes != null) {
                prepared[API_KEY_SNAKE_FIELD] =
                    Base64.getUrlEncoder().withoutPadding().encodeToString(keyBytes)
            }
            val partiallyConverted = partiallyConvertedFields(collectionPath, fields, data, prepared)
            preDecryptLegacyValues(prepared, collectionPath, entityId)
            val outbound = repairer.encryptOutbound(collectionPath, entityId, prepared)
            // Minimal merge-set: only the marker, per-field hash keys (new
            // hashes and cleared-field tombstones from the outbound
            // builder), and the stale snake deletes below. Untouched
            // non-sensitive fields are never rewritten back.
            val update =
                outbound
                    .filterKeys { it == FIRESTORE_ENVELOPE_FORMAT_FIELD || it.endsWith(HASH_KEY_SUFFIX) }
                    .toMutableMap()
            partiallyConverted.forEach { snakeField ->
                val serverField = FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collectionPath, snakeField).field
                // Undo the cleared-field hash delete: the crashed run already
                // sealed this field server-side and stored its hash.
                update[serverFieldHashKey(serverField)] = data[serverFieldHashKey(serverField)]
            }
            update[FIRESTORE_ENVELOPE_FORMAT_FIELD] = FIRESTORE_ENVELOPE_FORMAT_V2
            fields.forEach { snakeField ->
                val serverField = FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collectionPath, snakeField).field
                val hashKey = serverFieldHashKey(serverField)
                if (snakeField != serverField) {
                    if (data[snakeField] != null) {
                        update[snakeField] = FieldValue.delete()
                    }
                } else if (snakeField !in partiallyConverted &&
                    update[hashKey] !is String &&
                    data[snakeField] != null
                ) {
                    // Cleared shared field: no fresh envelope/hash owns the
                    // shared doc key this run, so the stale v1 value there
                    // is residue that would fail hydration ("present
                    // without content hash"); delete it. Re-encrypted and
                    // partially converted fields keep their String hash
                    // above and never reach this branch.
                    update[snakeField] = FieldValue.delete()
                }
            }
            firestore
                .document("users/$uid/$collectionPath/$entityId")
                .set(update, SetOptions.merge())
                .await()
        }

        /**
         * True only for markered api_credentials docs whose
         * encrypted_api_key is a raw Blob/ByteArray or is present without
         * its content hash; every other v2 doc keeps the skip rule.
         */
        private fun needsApiKeyBlobRepair(
            collectionPath: String,
            data: Map<String, Any?>,
        ): Boolean {
            if (collectionPath != API_CREDENTIALS_COLLECTION) return false
            val raw = data[API_KEY_SNAKE_FIELD] ?: return false
            val hash = data[serverFieldHashKey(API_KEY_SERVER_FIELD)] as? String
            return raw is Blob || raw is ByteArray || hash.isNullOrEmpty()
        }

        /**
         * Repairs one v2 api_credentials doc in place: seals the key bytes
         * (base64url) through one encryptBatch target and merge-sets ONLY
         * the new content hash plus the Blob delete. encryptOutbound must
         * NOT run here: absent snake fields (display_name/base_url) would
         * tombstone their existing hashes via cleared-field deletes.
         */
        private suspend fun repairApiKeyBlobDoc(
            uid: String,
            collectionPath: String,
            entityId: String,
            data: Map<String, Any?>,
        ) {
            val plaintext =
                when (val raw = data[API_KEY_SNAKE_FIELD]) {
                    is Blob -> Base64.getUrlEncoder().withoutPadding().encodeToString(raw.toBytes())
                    is ByteArray -> Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
                    is String -> raw
                    else ->
                        throw SensitiveBoundaryException(
                            message =
                                "Sensitive boundary failed for $collectionPath/$entityId: " +
                                    "field=$API_KEY_SNAKE_FIELD has non-string outbound value",
                            errorCode = "non_string_field",
                            collectionPath = collectionPath,
                            field = API_KEY_SERVER_FIELD,
                        )
                }
            val target = UserContentTarget(collectionPath, entityId, API_KEY_SERVER_FIELD)
            val results = userContentPort.encryptBatch(listOf(UserContentEncryptItem(target, plaintext)))
            val result = results.singleOrNull()
            val hash = result?.contentHashSha3Hex
            val basicOk = result != null && result.ok && !hash.isNullOrEmpty()
            val targetOk =
                result?.collection == collectionPath &&
                    result.entityId == entityId &&
                    result.field == API_KEY_SERVER_FIELD
            if (!(basicOk && targetOk)) {
                throw SensitiveBoundaryException(
                    message =
                        "Sensitive boundary failed for $collectionPath/$entityId: " +
                            "field=$API_KEY_SERVER_FIELD server encrypt failed " +
                            "(${result?.error ?: "result_mismatch"})",
                    errorCode = boundedErrorCode(result?.error ?: "result_mismatch"),
                    collectionPath = collectionPath,
                    field = API_KEY_SERVER_FIELD,
                )
            }
            val update =
                mutableMapOf<String, Any?>(
                    serverFieldHashKey(API_KEY_SERVER_FIELD) to hash,
                    API_KEY_SNAKE_FIELD to FieldValue.delete(),
                )
            firestore
                .document("users/$uid/$collectionPath/$entityId")
                .set(update, SetOptions.merge())
                .await()
        }

        /**
         * Rewrite-seam-only pre-decrypt (ENC-1389): v1 string values sealed
         * with the pre-AAD null form fail encryptOutbound's bound-AAD
         * decrypt, so try bound first, then the null-AAD local decrypt
         * (mirroring the blob decryptLegacyBytes shape). On success the
         * map carries plaintext, which encryptOutbound's passthrough
         * branch re-encrypts; on failure the value stays untouched so
         * encryptOutbound fails the doc contained as today. The shared
         * repairer/sync path gains no fallback. Registry-ref variants
         * (documents/studio handlers already normalize) keep the bound
         * path: their values decrypt bound or fail per-doc as today.
         */
        private fun preDecryptLegacyValues(
            prepared: MutableMap<String, Any?>,
            collectionPath: String,
            entityId: String,
        ) {
            val fields = catalog.firestoreFields(collectionPath)
            fields.forEach { snakeField ->
                val raw = prepared[snakeField] as? String ?: return@forEach
                if (!healer.isEncrypted(raw)) return@forEach
                val ref = FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collectionPath, snakeField)
                val bound = runCatching { healer.decryptForRead(ref, entityId, raw, "FIRESTORE") }.getOrNull()
                val plaintext =
                    bound ?: runCatching { localEncryption.decryptString(raw, ByteArray(0)) }.getOrNull()
                if (plaintext != null) {
                    prepared[snakeField] = plaintext
                }
            }
        }

        /**
         * Fields a crashed prior run already sealed server-side: the shared
         * snake==serverField key holds a server envelope (not a v1 device
         * envelope) beside its content hash. Those fields leave the
         * prepared map so the rerun keeps the stored envelope and hash and
         * converts only the remaining legacy fields.
         */
        private fun partiallyConvertedFields(
            collectionPath: String,
            fields: Set<String>,
            data: Map<String, Any?>,
            prepared: MutableMap<String, Any?>,
        ): Set<String> {
            val partial = mutableSetOf<String>()
            fields.forEach { snakeField ->
                val serverField = FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collectionPath, snakeField).field
                if (snakeField != serverField) return@forEach
                val raw = data[snakeField] as? String ?: return@forEach
                val hash = data[serverFieldHashKey(serverField)] as? String
                if (!hash.isNullOrEmpty() && !healer.isEncrypted(raw)) {
                    partial += snakeField
                    prepared.remove(snakeField)
                }
            }
            return partial
        }

        private suspend fun paginateCollection(
            uid: String,
            collectionPath: String,
            budget: RewriteBudget,
            consumer: suspend (DocumentSnapshot) -> Unit,
        ) {
            var query: Query = firestore.collection("users/$uid/$collectionPath")
            var hasMore = true
            while (hasMore && !budget.atLimit) {
                // Server-confirmed pages only, mirroring reconciliation: a
                // cached legacy page must never overwrite a newer envelope.
                val snapshot = query.limit(PAGE_SIZE).get(Source.SERVER).await()
                check(!snapshot.metadata.isFromCache) {
                    "Aborting legacy rewrite for $collectionPath: cached/partial page for uid=$uid"
                }
                snapshot.documents.filter { it.exists() }.forEach { document ->
                    consumer(document)
                }
                hasMore = snapshot.size() >= PAGE_SIZE
                if (hasMore) {
                    val lastDocument = snapshot.documents.last()
                    query = query.startAfter(lastDocument)
                }
            }
        }

        /**
         * Mutable per-run budgets shared across collections. The rewritten
         * cap (maxDocs) bounds successful conversions; the attempt ceiling
         * bounds total attempts separately (larger), so failed docs cannot
         * starve the rewritten budget.
         */
        private class RewriteBudget(
            private val maxDocs: Int,
        ) {
            var rewritten: Int = 0
            var failed: Int = 0
            var attempts: Int = 0
            var firstFailureErrorType: OperationErrorType? = null
                private set

            private val attemptCeiling: Int = if (maxDocs > 0) maxDocs * ATTEMPT_MULTIPLIER else 0

            val rewrittenCapReached: Boolean
                get() = maxDocs > 0 && rewritten >= maxDocs

            val atLimit: Boolean
                get() = rewrittenCapReached || (attemptCeiling > 0 && attempts >= attemptCeiling)

            fun recordFailure(errorType: OperationErrorType) {
                if (firstFailureErrorType == null) {
                    firstFailureErrorType = errorType
                }
            }

            private companion object {
                const val ATTEMPT_MULTIPLIER: Int = 10
            }
        }

        private companion object {
            const val PAGE_SIZE = 200L
            const val API_CREDENTIALS_COLLECTION: String = "api_credentials"
            const val API_KEY_SNAKE_FIELD: String = "encrypted_api_key"
            const val API_KEY_SERVER_FIELD: String = "encryptedApiKey"
        }
    }
