package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

/**
 * Decodes Firestore `sync_events` payloads into [FirestoreSyncEvent]. Rejects malformed
 * documents with exact, stable error messages so the upstream caller can surface the
 * precise validation failure to logs and tests.
 */
internal object FirestoreSyncEventCodec {
    private const val SUPPORTED_SCHEMA_VERSION = 1

    fun parse(data: Map<String, Any?>): FirestoreSyncEvent {
        val schemaVersion = supportedSchemaVersion(data)
        val sequence = requiredSequence(data)
        val collectionPath = requiredNonBlankString(data, key = "collectionPath")
        val entityId = requiredNonBlankString(data, key = "entityId")
        val operation = requiredOperation(data)
        return FirestoreSyncEvent(
            sequence = sequence,
            schemaVersion = schemaVersion ?: SUPPORTED_SCHEMA_VERSION,
            operation = operation,
            collectionPath = collectionPath,
            entityType = data.stringOrDefault(key = "entityType", defaultValue = collectionPath),
            entityId = entityId,
            entityPath = (data["entityPath"] as? String).orEmpty(),
            sourceExists = data.booleanOrDefault(key = "sourceExists", defaultValue = operation == "upsert"),
            sourceUpdatedAt = data.longOrZero(key = "sourceUpdatedAt"),
            sourceDeleted = data.booleanOrDefault(key = "sourceDeleted", defaultValue = operation == "delete"),
            deviceId = data["deviceId"] as? String,
            clientMutationId = data["clientMutationId"] as? String,
            triggerEventId = (data["triggerEventId"] as? String).orEmpty(),
            emittedAtMillis = data.longOrZero(key = "emittedAtMillis"),
        )
    }

    @Suppress("UseRequire")
    private fun supportedSchemaVersion(data: Map<String, Any?>): Int? {
        val schemaVersion = (data["schemaVersion"] as? Number)?.toInt()
        if (schemaVersion != null && schemaVersion != SUPPORTED_SCHEMA_VERSION) {
            throw IllegalArgumentException("unsupported sync event schema version: $schemaVersion")
        }
        return schemaVersion
    }

    @Suppress("UseRequire")
    private fun requiredSequence(data: Map<String, Any?>): Long =
        (data["sequence"] as? Number)?.toLong()
            ?: throw IllegalArgumentException("sync event missing sequence")

    @Suppress("UseRequire")
    private fun requiredNonBlankString(
        data: Map<String, Any?>,
        key: String,
    ): String =
        (data[key] as? String)?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("sync event missing $key")

    @Suppress("UseRequire")
    private fun requiredOperation(data: Map<String, Any?>): String {
        val operation = (data["operation"] as? String) ?: "upsert"
        if (operation != "upsert" && operation != "delete") {
            throw IllegalArgumentException("unsupported sync event operation: $operation")
        }
        return operation
    }

    private fun Map<String, Any?>.longOrZero(key: String): Long =
        (this[key] as? Number)?.toLong() ?: 0L

    private fun Map<String, Any?>.stringOrDefault(
        key: String,
        defaultValue: String,
    ): String = (this[key] as? String) ?: defaultValue

    private fun Map<String, Any?>.booleanOrDefault(
        key: String,
        defaultValue: Boolean,
    ): Boolean = (this[key] as? Boolean) ?: defaultValue
}
