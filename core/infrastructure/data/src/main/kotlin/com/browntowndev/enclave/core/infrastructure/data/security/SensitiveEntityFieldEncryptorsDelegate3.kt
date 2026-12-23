package com.browntowndev.enclave.core.infrastructure.data.security
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LiveVoiceProviderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderEntity

internal class SensitiveEntityFieldEncryptorsDelegate3 {
    fun encrypt(
        entity: ApiModelConfigurationEntity,
        healer: SensitivePersistenceSelfHealer,
    ): ApiModelConfigurationEntity =
        entity.copy(
            displayName = healer.repair("ApiModelConfigurationEntity", "displayName", entity.id.value, entity.displayName),
            customHeaders = healer.repair("ApiModelConfigurationEntity", "customHeaders", entity.id.value, entity.customHeaders),
            systemPrompt = healer.repair("ApiModelConfigurationEntity", "systemPrompt", entity.id.value, entity.systemPrompt),
        )

    fun encrypt(
        entity: LocalModelConfigurationEntity,
        healer: SensitivePersistenceSelfHealer,
    ): LocalModelConfigurationEntity =
        entity.copy(
            displayName = healer.repair("LocalModelConfigurationEntity", "displayName", entity.id.value, entity.displayName),
            systemPrompt = healer.repairNullable("LocalModelConfigurationEntity", "systemPrompt", entity.id.value, entity.systemPrompt),
        )

    fun encrypt(
        entity: TtsProviderEntity,
        healer: SensitivePersistenceSelfHealer,
    ): TtsProviderEntity =
        entity.copy(
            displayName = healer.repair("TtsProviderEntity", "displayName", entity.id, entity.displayName),
            voiceName = healer.repair("TtsProviderEntity", "voiceName", entity.id, entity.voiceName),
            modelName = healer.repairNullable("TtsProviderEntity", "modelName", entity.id, entity.modelName),
            baseUrl = healer.repairNullable("TtsProviderEntity", "baseUrl", entity.id, entity.baseUrl),
        )

    fun decrypt(
        entity: TtsProviderEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): TtsProviderEntity =
        entity.copy(
            displayName = healer.decrypt("TtsProviderEntity", "displayName", entity.id, entity.displayName, readRepairs),
            voiceName = healer.decrypt("TtsProviderEntity", "voiceName", entity.id, entity.voiceName, readRepairs),
            modelName = healer.decryptNullable("TtsProviderEntity", "modelName", entity.id, entity.modelName, readRepairs),
            baseUrl = healer.decryptNullable("TtsProviderEntity", "baseUrl", entity.id, entity.baseUrl, readRepairs),
        )

    fun encrypt(
        entity: LiveVoiceProviderEntity,
        healer: SensitivePersistenceSelfHealer,
    ): LiveVoiceProviderEntity =
        entity.copy(
            displayName = healer.repair("LiveVoiceProviderEntity", "displayName", entity.id, entity.displayName),
            voiceName = healer.repair("LiveVoiceProviderEntity", "voiceName", entity.id, entity.voiceName),
            modelName = healer.repairNullable("LiveVoiceProviderEntity", "modelName", entity.id, entity.modelName),
            baseUrl = healer.repairNullable("LiveVoiceProviderEntity", "baseUrl", entity.id, entity.baseUrl),
        )

    fun decrypt(
        entity: LiveVoiceProviderEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): LiveVoiceProviderEntity =
        entity.copy(
            displayName = healer.decrypt("LiveVoiceProviderEntity", "displayName", entity.id, entity.displayName, readRepairs),
            voiceName = healer.decrypt("LiveVoiceProviderEntity", "voiceName", entity.id, entity.voiceName, readRepairs),
            modelName = healer.decryptNullable("LiveVoiceProviderEntity", "modelName", entity.id, entity.modelName, readRepairs),
            baseUrl = healer.decryptNullable("LiveVoiceProviderEntity", "baseUrl", entity.id, entity.baseUrl, readRepairs),
        )

    fun decrypt(
        entity: ApiModelConfigurationEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): ApiModelConfigurationEntity =
        entity.copy(
            displayName =
                healer.decrypt(
                    "ApiModelConfigurationEntity",
                    "displayName",
                    entity.id.value,
                    entity.displayName,
                    readRepairs,
                ),
            customHeaders =
                healer.decrypt(
                    "ApiModelConfigurationEntity",
                    "customHeaders",
                    entity.id.value,
                    entity.customHeaders,
                    readRepairs,
                ),
            systemPrompt =
                healer.decrypt(
                    "ApiModelConfigurationEntity",
                    "systemPrompt",
                    entity.id.value,
                    entity.systemPrompt,
                    readRepairs,
                ),
        )

    fun decrypt(
        entity: LocalModelConfigurationEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): LocalModelConfigurationEntity =
        entity.copy(
            displayName = healer.decrypt("LocalModelConfigurationEntity", "displayName", entity.id.value, entity.displayName, readRepairs),
            systemPrompt =
                healer.decryptNullable(
                    "LocalModelConfigurationEntity",
                    "systemPrompt",
                    entity.id.value,
                    entity.systemPrompt,
                    readRepairs,
                ),
        )
}
