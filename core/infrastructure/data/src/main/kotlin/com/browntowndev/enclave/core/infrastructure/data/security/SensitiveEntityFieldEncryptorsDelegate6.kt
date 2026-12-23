package com.browntowndev.enclave.core.infrastructure.data.security
import com.browntowndev.enclave.core.infrastructure.data.local.MessageCommittedInferencePromptEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusMessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileFindingsEntity

internal class SensitiveEntityFieldEncryptorsDelegate6 {
    fun encrypt(
        entity: ProfileCorpusMessageEntity,
        healer: SensitivePersistenceSelfHealer,
    ): ProfileCorpusMessageEntity =
        entity.copy(
            content = healer.repair("ProfileCorpusMessageEntity", "content", entity.id, entity.content),
        )

    fun decrypt(
        entity: ProfileCorpusMessageEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): ProfileCorpusMessageEntity =
        entity.copy(
            content = healer.decrypt("ProfileCorpusMessageEntity", "content", entity.id, entity.content, readRepairs),
        )

    fun encrypt(
        entity: ProfileFindingsEntity,
        healer: SensitivePersistenceSelfHealer,
    ): ProfileFindingsEntity =
        entity.copy(
            content = healer.repair("ProfileFindingsEntity", "content", entity.id, entity.content),
        )

    fun decrypt(
        entity: ProfileFindingsEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): ProfileFindingsEntity =
        entity.copy(
            content = healer.decrypt("ProfileFindingsEntity", "content", entity.id, entity.content, readRepairs),
        )

    fun encrypt(
        entity: MessageCommittedInferencePromptEntity,
        healer: SensitivePersistenceSelfHealer,
    ): MessageCommittedInferencePromptEntity =
        entity.copy(
            inferenceContent =
                healer.repair(
                    "MessageCommittedInferencePromptEntity",
                    "inferenceContent",
                    entity.messageId.value,
                    entity.inferenceContent,
                ),
        )

    fun decrypt(
        entity: MessageCommittedInferencePromptEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): MessageCommittedInferencePromptEntity =
        entity.copy(
            inferenceContent =
                healer.decrypt(
                    "MessageCommittedInferencePromptEntity",
                    "inferenceContent",
                    entity.messageId.value,
                    entity.inferenceContent,
                    readRepairs,
                ),
        )
}
