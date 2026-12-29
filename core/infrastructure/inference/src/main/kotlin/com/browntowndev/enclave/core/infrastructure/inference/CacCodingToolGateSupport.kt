package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacProvisioningToolPolicy
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.CacToolErrorCode
import com.browntowndev.enclave.domain.model.cac.CacToolSoftFailure
import kotlinx.serialization.json.Json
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

internal fun parseStartArgs(argumentsJson: String): Pair<String?, String?> {
    val parsed =
        runCatching {
            val obj = Json.parseToJsonElement(argumentsJson).jsonObject
            obj.textField("environment") to obj.textField("project")
        }.getOrElse { null to null }
    return parsed
}

internal fun JsonObject.textField(name: String): String? = this[name]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

internal fun startResultJson(binding: CacChatBinding): String {
    val json =
        buildJsonObject {
            put("status", binding.status.name.lowercase())
            put("environment", binding.environment)
            put("project", binding.project)
            put("workdir", binding.workdir)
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
