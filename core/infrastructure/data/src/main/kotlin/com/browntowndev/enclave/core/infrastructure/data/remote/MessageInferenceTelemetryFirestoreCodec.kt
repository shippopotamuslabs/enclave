package com.browntowndev.enclave.core.infrastructure.data.remote

import com.browntowndev.enclave.core.infrastructure.data.local.MessageInferenceTelemetryEntity
import com.google.firebase.firestore.DocumentSnapshot

internal fun messageInferenceTelemetryToFirestoreMap(local: MessageInferenceTelemetryEntity): Map<String, Any?> =
    mapOf(
        "id" to local.id,
        "messageId" to local.messageId,
        "chatId" to local.chatId,
        "sequenceIndex" to local.sequenceIndex,
        "providerKey" to local.providerKey,
        "providerLabel" to local.providerLabel,
        "modelId" to local.modelId,
        "modelLabel" to local.modelLabel,
        "sourceKind" to local.sourceKind,
        "requestStartedAtMs" to local.requestStartedAtMs,
        "firstOutputTokenAtMs" to local.firstOutputTokenAtMs,
        "completedAtMs" to local.completedAtMs,
        "inputTokens" to local.inputTokens,
        "outputTokens" to local.outputTokens,
        "reasoningTokens" to local.reasoningTokens,
        "cachedInputTokens" to local.cachedInputTokens,
        "cacheReadInputTokens" to local.cacheReadInputTokens,
        "cacheWriteInputTokens" to local.cacheWriteInputTokens,
        "cacheCreationInputTokens" to local.cacheCreationInputTokens,
        "costUsdDecimal" to local.costUsdDecimal,
        "costStatus" to local.costStatus,
        "costSource" to local.costSource,
        "appVersionName" to local.appVersionName,
        "appVersionCode" to local.appVersionCode,
        "telemetrySchemaVersion" to local.telemetrySchemaVersion,
        "updated_at" to local.updatedAt,
        "deleted" to local.deleted,
    )

private data class RequiredTelemetryFields(
    val messageId: String,
    val chatId: String,
    val providerKey: String,
    val providerLabel: String,
    val modelId: String,
    val modelLabel: String,
    val sourceKind: String,
    val requestStartedAtMs: Long,
)

@Suppress("ComplexCondition")
private fun requiredTelemetryFields(doc: DocumentSnapshot): RequiredTelemetryFields? {
    val messageId = doc.getString("messageId")?.takeIf { it.isNotBlank() }
    val chatId = doc.getString("chatId")?.takeIf { it.isNotBlank() }
    val providerKey = doc.getString("providerKey")?.takeIf { it.isNotBlank() }
    val providerLabel = doc.getString("providerLabel")?.takeIf { it.isNotBlank() }
    val modelId = doc.getString("modelId")?.takeIf { it.isNotBlank() }
    val modelLabel = doc.getString("modelLabel")?.takeIf { it.isNotBlank() }
    val sourceKind = doc.getString("sourceKind")?.takeIf { it.isNotBlank() }
    val requestStartedAtMs = doc.getLong("requestStartedAtMs")
    if (
        messageId == null ||
        chatId == null ||
        providerKey == null ||
        providerLabel == null ||
        modelId == null ||
        modelLabel == null ||
        sourceKind == null ||
        requestStartedAtMs == null
    ) {
        return null
    }
    return RequiredTelemetryFields(
        messageId = messageId,
        chatId = chatId,
        providerKey = providerKey,
        providerLabel = providerLabel,
        modelId = modelId,
        modelLabel = modelLabel,
        sourceKind = sourceKind,
        requestStartedAtMs = requestStartedAtMs,
    )
}

internal fun messageInferenceTelemetryFromFirestore(doc: DocumentSnapshot): MessageInferenceTelemetryEntity? {
    val required = requiredTelemetryFields(doc) ?: return null

    return MessageInferenceTelemetryEntity(
        id = doc.id,
        messageId = required.messageId,
        chatId = required.chatId,
        sequenceIndex = doc.getLong("sequenceIndex")?.toInt() ?: 0,
        providerKey = required.providerKey,
        providerLabel = required.providerLabel,
        modelId = required.modelId,
        modelLabel = required.modelLabel,
        sourceKind = required.sourceKind,
        requestStartedAtMs = required.requestStartedAtMs,
        firstOutputTokenAtMs = doc.getLong("firstOutputTokenAtMs"),
        completedAtMs = doc.getLong("completedAtMs"),
        inputTokens = doc.getLong("inputTokens")?.toInt(),
        outputTokens = doc.getLong("outputTokens")?.toInt(),
        reasoningTokens = doc.getLong("reasoningTokens")?.toInt(),
        cachedInputTokens = doc.getLong("cachedInputTokens")?.toInt(),
        cacheReadInputTokens = doc.getLong("cacheReadInputTokens")?.toInt(),
        cacheWriteInputTokens = doc.getLong("cacheWriteInputTokens")?.toInt(),
        cacheCreationInputTokens = doc.getLong("cacheCreationInputTokens")?.toInt(),
        costUsdDecimal = doc.getString("costUsdDecimal"),
        costStatus = doc.getString("costStatus") ?: "UNAVAILABLE",
        costSource = doc.getString("costSource") ?: "NOT_AVAILABLE",
        appVersionName = doc.getString("appVersionName") ?: "unknown",
        appVersionCode = doc.getLong("appVersionCode") ?: 0L,
        telemetrySchemaVersion = doc.getLong("telemetrySchemaVersion")?.toInt() ?: 1,
        pendingSync = 0,
        updatedAt = doc.getLong("updated_at") ?: 0L,
        deleted = doc.getBoolean("deleted") ?: false,
    )
}
