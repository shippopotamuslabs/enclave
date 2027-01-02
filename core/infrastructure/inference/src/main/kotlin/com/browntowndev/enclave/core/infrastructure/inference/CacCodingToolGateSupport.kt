package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacProvisioningToolPolicy
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.CacToolErrorCode
import com.browntowndev.enclave.domain.model.cac.CacToolSoftFailure
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal fun interceptGatedTool(
    binding: CacChatBinding?,
    toolName: String,
): CacCodingToolGate.Decision =
    when {
        binding == null || binding.pendingStop || binding.status.isTerminal ->
            softFail(CacToolSoftFailure(CacToolErrorCode.NO_ACTIVE_CODING_SESSION))
        binding.status == CacSessionStatus.PROVISIONING &&
            !CacProvisioningToolPolicy.isAllowedWhileProvisioning(toolName) ->
            softFail(CacToolSoftFailure(CacToolErrorCode.CODING_SESSION_PROVISIONING))
        else -> CacCodingToolGate.Decision.PassThrough
    }

internal data class ParsedStartArgs(
    val environment: String?,
    val project: String?,
    val branch: String?,
    val checkpointId: String?,
)

/**
 * Parses [argumentsJson] for `start_coding_session`, returning null when the
 * arguments are malformed (ENC-1471 / ENC-1493): not a JSON object, unparsable,
 * or an `environment`/`project`/`branch`/`checkpoint_id` value that is present
 * but not a non-blank string. Malformed arguments must never fall back to defaults
 * silently; the caller soft-fails so the model can retry with valid arguments.
 * Absent or JSON-null fields parse to null.
 */
internal fun parseStartArgs(argumentsJson: String): ParsedStartArgs? =
    runCatching {
        val obj = Json.parseToJsonElement(argumentsJson).jsonObject
        ParsedStartArgs(
            environment = obj.startArgField("environment"),
            project = obj.startArgField("project"),
            branch = obj.startArgField("branch"),
            checkpointId = obj.startArgField("checkpoint_id"),
        )
    }.getOrNull()

/** Model-facing failure for malformed start arguments, next to the field knowledge that defines them. */
internal fun malformedStartArgsFailure(): CacToolSoftFailure =
    CacToolSoftFailure(
        CacToolErrorCode.INVALID_ARGUMENT,
        "Invalid arguments for start_coding_session: expected a JSON object with " +
            "optional string 'environment', 'project', 'branch', and 'checkpoint_id'. " +
            "Retry with valid arguments; no session was started.",
    )

private fun JsonObject.startArgField(name: String): String? {
    val element = this[name] ?: return null
    val primitive = element.jsonPrimitive
    if (primitive is JsonNull) return null
    val content = primitive.contentOrNull
    require(primitive.isString && !content.isNullOrBlank())
    return content
}

internal fun startResultJson(binding: CacChatBinding): String {
    val json =
        buildJsonObject {
            put("status", binding.status.name.lowercase())
            put("environment", binding.environment)
            put("project", binding.project)
            put("workdir", binding.workdir)
            // ENC-1466: forward the daemon's outbox placement so the model
            // learns where finished deliverables go without reading the contract.
            if (binding.outboxDir.isNotBlank()) put("outbox_dir", binding.outboxDir)
            if (binding.outboxGuidance.isNotBlank()) put("outbox_guidance", binding.outboxGuidance)
            put(
                "living_contract_path",
                com.browntowndev.enclave.domain.model.cac.LivingDocumentContract.CONTRACT_PATH,
            )
        }
    return json.toString()
}

internal fun softFail(failure: CacToolSoftFailure): CacCodingToolGate.Decision.SoftFail {
    val resultJson =
        buildJsonObject {
            put("error", failure.code.code)
            put("message", failure.message)
        }.toString()
    return CacCodingToolGate.Decision.SoftFail(resultJson)
}
