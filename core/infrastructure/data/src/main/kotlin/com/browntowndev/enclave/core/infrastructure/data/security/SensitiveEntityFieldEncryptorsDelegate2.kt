package com.browntowndev.enclave.core.infrastructure.data.security
import com.browntowndev.enclave.core.infrastructure.data.local.MessageFileEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageVisionAnalysisEntity
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceEntity

internal class SensitiveEntityFieldEncryptorsDelegate2 {
    fun encrypt(
        entity: MessageVisionAnalysisEntity,
        healer: SensitivePersistenceSelfHealer,
    ): MessageVisionAnalysisEntity =
        entity.copy(
            imageUri = healer.repair("MessageVisionAnalysisEntity", "imageUri", entity.id, entity.imageUri),
            promptText = healer.repair("MessageVisionAnalysisEntity", "promptText", entity.id, entity.promptText),
            analysisText = healer.repair("MessageVisionAnalysisEntity", "analysisText", entity.id, entity.analysisText),
        )

    fun decrypt(
        entity: MessageVisionAnalysisEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): MessageVisionAnalysisEntity =
        entity.copy(
            imageUri = healer.decrypt("MessageVisionAnalysisEntity", "imageUri", entity.id, entity.imageUri, readRepairs),
            promptText = healer.decrypt("MessageVisionAnalysisEntity", "promptText", entity.id, entity.promptText, readRepairs),
            analysisText = healer.decrypt("MessageVisionAnalysisEntity", "analysisText", entity.id, entity.analysisText, readRepairs),
        )

    fun encrypt(
        entity: MessageFileEntity,
        healer: SensitivePersistenceSelfHealer,
    ): MessageFileEntity =
        entity.copy(
            name = healer.repair("MessageFileEntity", "name", entity.id, entity.name),
            content = healer.repair("MessageFileEntity", "content", entity.id, entity.content),
            remoteUrl = healer.repairNullable("MessageFileEntity", "remoteUrl", entity.id, entity.remoteUrl),
            stagingRemoteUrl = healer.repairNullable("MessageFileEntity", "stagingRemoteUrl", entity.id, entity.stagingRemoteUrl),
        )

    fun decrypt(
        entity: MessageFileEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): MessageFileEntity =
        entity.copy(
            name = healer.decrypt("MessageFileEntity", "name", entity.id, entity.name, readRepairs),
            content = healer.decrypt("MessageFileEntity", "content", entity.id, entity.content, readRepairs),
            remoteUrl = healer.decryptNullable("MessageFileEntity", "remoteUrl", entity.id, entity.remoteUrl, readRepairs),
            stagingRemoteUrl =
                healer.decryptNullable(
                    "MessageFileEntity",
                    "stagingRemoteUrl",
                    entity.id,
                    entity.stagingRemoteUrl,
                    readRepairs,
                ),
        )

    fun encrypt(
        entity: WebSearchSourceEntity,
        healer: SensitivePersistenceSelfHealer,
    ): WebSearchSourceEntity =
        entity.copy(
            title = healer.repair("WebSearchSourceEntity", "title", entity.id, entity.title),
            url = healer.repair("WebSearchSourceEntity", "url", entity.id, entity.url),
            content = healer.repair("WebSearchSourceEntity", "content", entity.id, entity.content),
        )

    fun decrypt(
        entity: WebSearchSourceEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): WebSearchSourceEntity =
        entity.copy(
            title = healer.decrypt("WebSearchSourceEntity", "title", entity.id, entity.title, readRepairs),
            url = healer.decrypt("WebSearchSourceEntity", "url", entity.id, entity.url, readRepairs),
            content = healer.decrypt("WebSearchSourceEntity", "content", entity.id, entity.content, readRepairs),
        )

    fun encrypt(
        entity: MessageTranscriptSegmentEntity,
        healer: SensitivePersistenceSelfHealer,
    ): MessageTranscriptSegmentEntity = entity.copy(text = healer.repair("MessageTranscriptSegmentEntity", "text", entity.id, entity.text))

    fun decrypt(
        entity: MessageTranscriptSegmentEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): MessageTranscriptSegmentEntity =
        entity.copy(text = healer.decrypt("MessageTranscriptSegmentEntity", "text", entity.id, entity.text, readRepairs))
}
