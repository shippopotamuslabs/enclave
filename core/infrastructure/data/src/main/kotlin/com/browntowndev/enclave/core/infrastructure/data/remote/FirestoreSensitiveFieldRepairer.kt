package com.browntowndev.enclave.core.infrastructure.data.remote

import com.browntowndev.enclave.application.port.content.UserContentBatchDecryptResult
import com.browntowndev.enclave.application.port.content.UserContentBatchEncryptResult
import com.browntowndev.enclave.application.port.content.UserContentEncryptItem
import com.browntowndev.enclave.application.port.content.UserContentPort
import com.browntowndev.enclave.application.port.content.UserContentException
import com.browntowndev.enclave.application.port.content.UserContentTarget
import com.browntowndev.enclave.core.infrastructure.data.security.PersistenceBoundary
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveBoundaryException
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveFieldCatalog
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveFieldRef
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRepairAction
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRepairEvent
import com.browntowndev.enclave.core.infrastructure.data.security.boundedErrorCode
import com.browntowndev.enclave.domain.model.error.HttpStatusCodes
import com.google.firebase.firestore.FieldValue
import kotlinx.coroutines.CancellationException
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Firestore boundary for sensitive fields (ENC-1387).
 *
 * Outbound ([encryptOutbound]): plaintext goes to [UserContentPort.encryptBatch];
 * the server stores the envelope. The returned document omits every sensitive
 * snake_case field and instead carries per-field `<serverField>ContentHashSha3Hex`
 * plus `envelopeFormat=2` (see [FirestoreSensitiveFieldRefMapping]). No plaintext
 * and no device-key envelope reaches Firestore.
 *
 * Inbound ([hydrateInbound]): v2 docs (marker present) decrypt each hashed field
 * via [UserContentPort.decryptBatch], then run the legacy [repairInbound] so the
 * plaintext lands in Room through the existing Room-side encryption path. A
 * field whose hash matches the Room-side sidecar ([ServerContentHashCache])
 * and whose current Room value decrypts locally skips the server call and
 * reuses the local plaintext instead (ENC-1393); every other field decrypts
 * via the server exactly as before. Any
 * per-item failure throws [SensitiveBoundaryException] before anything applies
 * (fail-closed: no plaintext fallback, no empty overwrite). Docs without the
 * marker that still carry catalog fields are legacy v1 device-key envelopes:
 * ENC-1389 deleted the device-key cloud read, so they fail closed with the
 * same permanent [SensitiveBoundaryException] classification until the
 * startup rewrite pass converts them. A markerless doc with no catalog
 * fields present is a cleared doc and hydrates as one. The Room boundary
 * itself is unchanged and still device-key encrypted.
 */
@Singleton
open class FirestoreSensitiveFieldRepairer
    @Inject
    constructor(
        private val catalog: SensitiveFieldCatalog,
        private val healer: SensitivePersistenceSelfHealer,
        private val userContentPort: UserContentPort,
        private val contentHashCache: ServerContentHashCache,
    ) {
        /** Cache-less construction: server hydration on every apply (pre-ENC-1393 behavior). */
        constructor(
            catalog: SensitiveFieldCatalog,
            healer: SensitivePersistenceSelfHealer,
            userContentPort: UserContentPort,
        ) : this(catalog, healer, userContentPort, NoOpServerContentHashCache)

        private val events = mutableListOf<SensitiveRepairEvent>()

        open suspend fun encryptOutbound(
            collectionPath: String,
            entityId: String,
            data: Map<String, Any?>,
        ): Map<String, Any?> {
            val fields = catalog.firestoreFields(collectionPath)
            if (fields.isEmpty()) return data
            val items = collectEncryptItems(collectionPath, entityId, data, fields)
            val includedServerFields = items.map { it.target.field }.toSet()
            val clearedFields =
                fields.filter { field ->
                    FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collectionPath, field).field !in includedServerFields
                }
            if (items.isEmpty()) {
                val output = data.toMutableMap()
                fields.forEach { output.remove(it) }
                applyClearedDeletes(collectionPath, output, clearedFields)
                return output
            }
            val results =
                callBatch(collectionPath, entityId, "encrypt") { userContentPort.encryptBatch(items) }
            val output = data.toMutableMap()
            fields.forEach { output.remove(it) }
            val applied = applyEncryptResults(collectionPath, entityId, output, items, results)
            applyClearedDeletes(collectionPath, applied as MutableMap<String, Any?>, clearedFields)
            return applied
        }

        open suspend fun hydrateInbound(
            collectionPath: String,
            entityId: String,
            data: Map<String, Any?>,
        ): Map<String, Any?> {
            val fields = catalog.firestoreFields(collectionPath)
            if (!isServerEnvelopeDoc(data)) {
                failOnLegacyFields(collectionPath, entityId, fields, data)
            }
            val targetsBySnakeField =
                fields
                    .mapNotNull { field ->
                        val ref = FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collectionPath, field)
                        val hashKey = serverFieldHashKey(ref.field)
                        val hash = data[hashKey] as? String
                        val present = data.containsKey(field) && data[field] != null
                        if (present && hash.isNullOrEmpty()) {
                            throw boundaryFailure(
                                collectionPath,
                                entityId,
                                "field=$field present on v2 doc without content hash",
                                errorCode = "missing_content_hash",
                                field = ref.field,
                            )
                        }
                        if (hash.isNullOrEmpty()) null else field to UserContentTarget(collectionPath, entityId, ref.field)
                    }.toMap()
            val hydrated = data.toMutableMap()
            fields.forEach { hydrated.remove(it) }
            if (targetsBySnakeField.isEmpty()) {
                return repairInbound(collectionPath, entityId, hydrated)
            }
            // ENC-1393: fields whose sidecar hash matches the doc hash and
            // whose current Room value decrypts locally reuse the local
            // plaintext; only the remaining subset goes to the server.
            val serverTargets = mutableMapOf<String, UserContentTarget>()
            targetsBySnakeField.forEach { (snakeField, target) ->
                val docHash = data[serverFieldHashKey(target.field)] as String
                val localPlaintext =
                    contentHashCache.localPlaintext(collectionPath, entityId, snakeField, target.field, docHash)
                if (localPlaintext != null) {
                    hydrated[snakeField] = localPlaintext
                    val ref = FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collectionPath, snakeField)
                    events += SensitiveRepairEvent(ref, SensitiveRepairAction.REPAIRED, entityId, "ROOM")
                } else {
                    serverTargets[snakeField] = target
                }
            }
            if (serverTargets.isNotEmpty()) {
                val results =
                    callBatch(collectionPath, entityId, "decrypt") { userContentPort.decryptBatch(serverTargets.values.toList()) }
                applyDecryptResults(collectionPath, entityId, serverTargets, results, hydrated)
            }
            return repairInbound(collectionPath, entityId, hydrated)
        }

        /**
         * Records the doc hashes of a v2 doc that was just successfully
         * hydrated and applied, and deletes sidecar rows for its cleared
         * fields (hash key absent inbound). Legacy v1 docs record nothing.
         * Never throws: the cache degrades failures to a later re-hydration.
         */
        open suspend fun recordHydratedContentHashes(
            collectionPath: String,
            entityId: String,
            originalData: Map<String, Any?>,
        ) {
            if (!isServerEnvelopeDoc(originalData)) return
            val (hashes, clearedServerFields) =
                hydratedContentHashAcks(catalog.firestoreFields(collectionPath), collectionPath, originalData)
            contentHashCache.recordHashes(collectionPath, entityId, hashes, clearedServerFields)
        }

        /** Drops every sidecar row for one entity (local delete applied). Never throws. */
        open suspend fun deleteContentHashes(
            collectionPath: String,
            entityId: String,
        ) {
            contentHashCache.deleteEntityHashes(collectionPath, entityId)
        }

        open fun repairInbound(
            collectionPath: String,
            entityId: String,
            data: Map<String, Any?>,
        ): Map<String, Any?> {
            if (collectionPath == "api_keys" && data.containsKey("api_key")) {
                events +=
                    SensitiveRepairEvent(
                        ref = SensitiveFieldRef("ApiKeyManager", "api_key", PersistenceBoundary.FIRESTORE, collectionPath),
                        action = SensitiveRepairAction.REJECTED_UNSUPPORTED_FIELD,
                        entityId = entityId,
                        sourceSide = "FIRESTORE",
                    )
                return data - "api_key"
            }
            return repairMap(collectionPath = collectionPath, entityId = entityId, data = data, sourceSide = "FIRESTORE")
        }

        fun sanitizedEvents(): List<SensitiveRepairEvent> = events.toList()

        private fun collectEncryptItems(
            collectionPath: String,
            entityId: String,
            data: Map<String, Any?>,
            fields: Set<String>,
        ): List<UserContentEncryptItem> =
            fields.mapNotNull { field ->
                val rawValue = data[field]
                if (rawValue != null && rawValue !is String) {
                    val refType = FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collectionPath, field)
                    throw boundaryFailure(
                        collectionPath,
                        entityId,
                        "field=$field has non-string outbound value",
                        errorCode = "non_string_field",
                        field = refType.field,
                    )
                }
                val value = rawValue as? String
                val ref = FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collectionPath, field)
                val plaintext =
                    value?.let { stored ->
                        if (!healer.isEncrypted(stored)) {
                            stored
                        } else {
                            healer.decryptForRead(ref, entityId, stored, "ROOM")
                                ?: throw boundaryFailure(
                                    collectionPath,
                                    entityId,
                                    "field=$field device-key decrypt failed",
                                    errorCode = "device_key_decrypt_failed",
                                    field = ref.field,
                                )
                        }
                    }
                if (plaintext.isNullOrEmpty()) {
                    null
                } else {
                    UserContentEncryptItem(UserContentTarget(collectionPath, entityId, ref.field), plaintext)
                }
            }

        private fun applyEncryptResults(
            collectionPath: String,
            entityId: String,
            output: MutableMap<String, Any?>,
            items: List<UserContentEncryptItem>,
            results: List<UserContentBatchEncryptResult>,
        ): Map<String, Any?> {
            val resultsByTarget =
                indexBatchResults(
                    results = results,
                    targetOf = { Triple(it.collection, it.entityId, it.field) },
                    collectionPath = collectionPath,
                    entityId = entityId,
                    expectedCount = items.size,
                )
            items.forEach { item ->
                val result =
                    resultsByTarget[Triple(item.target.collection, item.target.entityId, item.target.field)]
                        ?: throw boundaryFailure(
                            collectionPath,
                            entityId,
                            "encryptBatch result missing for field=${item.target.field}",
                            errorCode = "result_mismatch",
                            field = item.target.field,
                        )
                val hash = result.contentHashSha3Hex
                if (!result.ok || hash.isNullOrEmpty()) {
                    throw boundaryFailure(
                        collectionPath,
                        entityId,
                        "field=${item.target.field} server encrypt failed (${result.error ?: "missing hash"})",
                        errorCode = boundedErrorCode(result.error),
                        field = item.target.field,
                    )
                }
                output[serverFieldHashKey(item.target.field)] = hash
                val ref =
                    FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collectionPath, item.target.field)
                events += SensitiveRepairEvent(ref, SensitiveRepairAction.REPAIRED, entityId, "ROOM")
            }
            output[FIRESTORE_ENVELOPE_FORMAT_FIELD] = FIRESTORE_ENVELOPE_FORMAT_V2
            return output
        }

        private fun applyDecryptResults(
            collectionPath: String,
            entityId: String,
            targetsBySnakeField: Map<String, UserContentTarget>,
            results: List<UserContentBatchDecryptResult>,
            hydrated: MutableMap<String, Any?>,
        ) {
            val resultsByTarget =
                indexBatchResults(
                    results = results,
                    targetOf = { Triple(it.collection, it.entityId, it.field) },
                    collectionPath = collectionPath,
                    entityId = entityId,
                    expectedCount = targetsBySnakeField.size,
                )
            targetsBySnakeField.entries.forEach { (snakeField, target) ->
                val result =
                    resultsByTarget[Triple(target.collection, target.entityId, target.field)]
                        ?: throw boundaryFailure(
                            collectionPath,
                            entityId,
                            "decryptBatch result missing for field=${target.field}",
                            errorCode = "result_mismatch",
                            field = target.field,
                        )
                val plaintext = result.plaintext
                if (!result.ok || plaintext == null) {
                    throw boundaryFailure(
                        collectionPath,
                        entityId,
                        "decrypt failed for ${target.field} (${result.error ?: "missing plaintext"})",
                        errorCode = boundedErrorCode(result.error),
                        field = target.field,
                    )
                }
                hydrated[snakeField] = plaintext
                val ref = FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collectionPath, snakeField)
                events += SensitiveRepairEvent(ref, SensitiveRepairAction.REPAIRED, entityId, "FIRESTORE")
            }
        }

        private fun repairMap(
            collectionPath: String,
            entityId: String,
            data: Map<String, Any?>,
            sourceSide: String,
        ): Map<String, Any?> {
            val fields = catalog.firestoreFields(collectionPath)
            if (fields.isEmpty()) return data

            return data.mapValues { (field, value) ->
                if (field !in fields) return@mapValues value
                val stringValue = value as? String ?: return@mapValues value
                val ref = FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collectionPath, field)
                val result =
                    healer.repairString(
                        ref = ref,
                        entityId = entityId,
                        value = stringValue,
                        sourceSide = sourceSide,
                    )
                result.event?.let(events::add)
                result.value
            }
        }

    }

/**
 * ENC-1389: the legacy device-key cloud read is deleted. A markerless doc
 * that still carries a catalog field (legacy v1 envelope, plaintext, or
 * the api_credentials Blob) fails closed permanently; the startup rewrite
 * pass converts such docs before sync applies them. Markerless docs with
 * no catalog field present are cleared docs and fall through.
 */
private fun failOnLegacyFields(
    collectionPath: String,
    entityId: String,
    fields: Set<String>,
    data: Map<String, Any?>,
) {
    val legacyField = fields.firstOrNull { data[it] != null } ?: return
    val ref = FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collectionPath, legacyField)
    throw boundaryFailure(
        collectionPath,
        entityId,
        "field=$legacyField present on legacy non-v2 doc",
        errorCode = "legacy_envelope_format",
        field = ref.field,
    )
}

/**
 * Cleared (empty/null/absent) catalog fields tombstone their prior hash key
 * so a merge write cannot resurrect stale content, and delete the snake key
 * as well. For a shared snake==serverField key the cleared field has no
 * fresh server envelope this run, so the doc key still holds the prior
 * version's envelope: deleting only the hash would leave that residue
 * failing hydration ("present without content hash") forever. Deleting the
 * shared key is safe here because cleared fields never reach the server
 * encrypt batch (no putField overwrites them), unlike re-encrypted fields
 * whose shared key must keep the fresh envelope.
 */
private fun applyClearedDeletes(
    collectionPath: String,
    output: MutableMap<String, Any?>,
    clearedFields: Collection<String>,
) {
    clearedFields.forEach { snakeField ->
        val serverField =
            FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collectionPath, snakeField).field
        output[serverFieldHashKey(serverField)] = FieldValue.delete()
        output[snakeField] = FieldValue.delete()
    }
}

/** Indexes batch results by their (collection, entityId, field) target triple; fail-closed on mismatch. */
private fun <R> indexBatchResults(
    results: List<R>,
    targetOf: (R) -> Triple<String, String, String>,
    collectionPath: String,
    entityId: String,
    expectedCount: Int,
): Map<Triple<String, String, String>, R> {
    val byTarget = mutableMapOf<Triple<String, String, String>, R>()
    results.forEach { result ->
        val key = targetOf(result)
        if (byTarget.put(key, result) != null) {
            throw SensitiveBoundaryException(
                message = "Sensitive boundary failed for $collectionPath/$entityId: duplicate batch result for field=${key.third}",
                errorCode = "result_mismatch",
                collectionPath = collectionPath,
                field = key.third,
            )
        }
    }
    if (results.size != expectedCount) {
        throw SensitiveBoundaryException(
            message = "Sensitive boundary failed for $collectionPath/$entityId: batch result count mismatch",
            errorCode = "result_mismatch",
            collectionPath = collectionPath,
        )
    }
    return byTarget
}

private suspend fun <T> callBatch(
    collectionPath: String,
    entityId: String,
    phase: String,
    block: suspend () -> T,
): T =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: UserContentException) {
        // 5xx / 429 / transport (no status) failures are transient: propagate for retry.
        val status = e.httpStatus
        if (status == null || status == HttpStatusCodes.TOO_MANY_REQUESTS ||
            status in HttpStatusCodes.SERVER_ERROR_MIN..HttpStatusCodes.SERVER_ERROR_MAX
        ) {
            throw e
        }
        throw SensitiveBoundaryException(
            message = "Sensitive boundary failed for $collectionPath/$entityId: Server $phase failed for $collectionPath/$entityId",
            cause = e,
            errorCode = boundedErrorCode("http_$status"),
            collectionPath = collectionPath,
        )
    } catch (e: IOException) {
        throw e
    } catch (e: Exception) {
        throw SensitiveBoundaryException(
            message = "Sensitive boundary failed for $collectionPath/$entityId: Server $phase failed for $collectionPath/$entityId",
            cause = e,
            errorCode = boundedErrorCode("local_${e::class.simpleName}"),
            collectionPath = collectionPath,
        )
    }

private fun boundaryFailure(
    collectionPath: String,
    entityId: String,
    detail: String,
    errorCode: String = "boundary_failure",
    field: String? = null,
): SensitiveBoundaryException =
    SensitiveBoundaryException(
        message = "Sensitive boundary failed for $collectionPath/$entityId: $detail",
        errorCode = errorCode,
        collectionPath = collectionPath,
        field = field,
    )

/** Hashes present plus cleared server fields for a hydrated v2 doc (ENC-1393). */
private fun hydratedContentHashAcks(
    fields: Set<String>,
    collectionPath: String,
    originalData: Map<String, Any?>,
): Pair<Map<String, String>, List<String>> {
    val hashes = mutableMapOf<String, String>()
    val clearedServerFields = mutableListOf<String>()
    fields.forEach { snakeField ->
        val ref = FirestoreSensitiveFieldRefMapping.sensitiveFieldRef(collectionPath, snakeField)
        val hash = originalData[serverFieldHashKey(ref.field)] as? String
        if (hash.isNullOrEmpty()) {
            clearedServerFields += ref.field
        } else {
            hashes[ref.field] = hash
        }
    }
    return hashes to clearedServerFields
}

