package com.browntowndev.enclave.core.infrastructure.data.security

import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ChatSummaryEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemStateEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LiveVoiceProviderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageCommittedInferencePromptEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageFileEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageVisionAnalysisEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusConversationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusMessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileFindingsEntity
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceEntity

// ENC-1433: per-entity encrypt/decrypt overload facade; each overload delegates to the part delegates so DAO call sites keep one entry point.
@Suppress("TooManyFunctions")
object SensitiveEntityFieldEncryptors {
    private val part1Delegate = SensitiveEntityFieldEncryptorsDelegate1()
    private val part2Delegate = SensitiveEntityFieldEncryptorsDelegate2()
    private val part3Delegate = SensitiveEntityFieldEncryptorsDelegate3()
    private val part4Delegate = SensitiveEntityFieldEncryptorsDelegate4()
    private val part5Delegate = SensitiveEntityFieldEncryptorsDelegate5()
    private val part6Delegate = SensitiveEntityFieldEncryptorsDelegate6()
    private val part7Delegate = SensitiveEntityFieldEncryptorsDelegate7()

    fun encrypt(
        entity: ChatEntity,
        healer: SensitivePersistenceSelfHealer,
    ): ChatEntity = part1Delegate.encrypt(entity, healer)

    fun decrypt(
        entity: ChatEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): ChatEntity = part1Delegate.decrypt(entity, healer, readRepairs)

    fun encrypt(
        entity: MessageEntity,
        healer: SensitivePersistenceSelfHealer,
    ): MessageEntity = part1Delegate.encrypt(entity, healer)

    fun decrypt(
        entity: MessageEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): MessageEntity = part1Delegate.decrypt(entity, healer, readRepairs)

    fun encrypt(
        entity: ChatSummaryEntity,
        healer: SensitivePersistenceSelfHealer,
    ): ChatSummaryEntity = part1Delegate.encrypt(entity, healer)

    fun decrypt(
        entity: ChatSummaryEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): ChatSummaryEntity = part1Delegate.decrypt(entity, healer, readRepairs)

    fun encrypt(
        entity: MemoriesEntity,
        healer: SensitivePersistenceSelfHealer,
    ): MemoriesEntity = part1Delegate.encrypt(entity, healer)

    fun decrypt(
        entity: MemoriesEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): MemoriesEntity = part1Delegate.decrypt(entity, healer, readRepairs)

    fun encrypt(
        entity: MessageVisionAnalysisEntity,
        healer: SensitivePersistenceSelfHealer,
    ): MessageVisionAnalysisEntity = part2Delegate.encrypt(entity, healer)

    fun decrypt(
        entity: MessageVisionAnalysisEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): MessageVisionAnalysisEntity = part2Delegate.decrypt(entity, healer, readRepairs)

    fun encrypt(
        entity: MessageFileEntity,
        healer: SensitivePersistenceSelfHealer,
    ): MessageFileEntity = part2Delegate.encrypt(entity, healer)

    fun decrypt(
        entity: MessageFileEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): MessageFileEntity = part2Delegate.decrypt(entity, healer, readRepairs)

    fun encrypt(
        entity: WebSearchSourceEntity,
        healer: SensitivePersistenceSelfHealer,
    ): WebSearchSourceEntity = part2Delegate.encrypt(entity, healer)

    fun decrypt(
        entity: WebSearchSourceEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): WebSearchSourceEntity = part2Delegate.decrypt(entity, healer, readRepairs)

    fun encrypt(
        entity: MessageTranscriptSegmentEntity,
        healer: SensitivePersistenceSelfHealer,
    ): MessageTranscriptSegmentEntity = part2Delegate.encrypt(entity, healer)

    fun decrypt(
        entity: MessageTranscriptSegmentEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): MessageTranscriptSegmentEntity = part2Delegate.decrypt(entity, healer, readRepairs)

    fun encrypt(
        entity: ApiModelConfigurationEntity,
        healer: SensitivePersistenceSelfHealer,
    ): ApiModelConfigurationEntity = part3Delegate.encrypt(entity, healer)

    fun encrypt(
        entity: LocalModelConfigurationEntity,
        healer: SensitivePersistenceSelfHealer,
    ): LocalModelConfigurationEntity = part3Delegate.encrypt(entity, healer)

    fun encrypt(
        entity: TtsProviderEntity,
        healer: SensitivePersistenceSelfHealer,
    ): TtsProviderEntity = part3Delegate.encrypt(entity, healer)

    fun decrypt(
        entity: TtsProviderEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): TtsProviderEntity = part3Delegate.decrypt(entity, healer, readRepairs)

    fun encrypt(
        entity: LiveVoiceProviderEntity,
        healer: SensitivePersistenceSelfHealer,
    ): LiveVoiceProviderEntity = part3Delegate.encrypt(entity, healer)

    fun decrypt(
        entity: LiveVoiceProviderEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): LiveVoiceProviderEntity = part3Delegate.decrypt(entity, healer, readRepairs)

    fun encrypt(
        entity: MediaProviderEntity,
        healer: SensitivePersistenceSelfHealer,
    ): MediaProviderEntity = part4Delegate.encrypt(entity, healer)

    fun decrypt(
        entity: MediaProviderEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): MediaProviderEntity = part4Delegate.decrypt(entity, healer, readRepairs)

    fun encrypt(
        entity: ApiCredentialsEntity,
        healer: SensitivePersistenceSelfHealer,
    ): ApiCredentialsEntity = part4Delegate.encrypt(entity, healer)

    fun decrypt(
        entity: ApiCredentialsEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): ApiCredentialsEntity = part4Delegate.decrypt(entity, healer, readRepairs)

    fun decrypt(
        entity: ApiModelConfigurationEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): ApiModelConfigurationEntity = part3Delegate.decrypt(entity, healer, readRepairs)

    fun decrypt(
        entity: LocalModelConfigurationEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): LocalModelConfigurationEntity = part3Delegate.decrypt(entity, healer, readRepairs)

    fun encrypt(
        entity: LibraryFolderEntity,
        healer: SensitivePersistenceSelfHealer,
    ): LibraryFolderEntity = part4Delegate.encrypt(entity, healer)

    fun decrypt(
        entity: LibraryFolderEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): LibraryFolderEntity = part4Delegate.decrypt(entity, healer, readRepairs)

    fun encrypt(
        entity: LibraryItemEntity,
        healer: SensitivePersistenceSelfHealer,
    ): LibraryItemEntity = part5Delegate.encrypt(entity, healer)

    fun decrypt(
        entity: LibraryItemEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): LibraryItemEntity = part5Delegate.decrypt(entity, healer, readRepairs)

    fun encrypt(
        entity: ProfileCorpusConversationEntity,
        healer: SensitivePersistenceSelfHealer,
    ): ProfileCorpusConversationEntity = part5Delegate.encrypt(entity, healer)

    fun decrypt(
        entity: ProfileCorpusConversationEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): ProfileCorpusConversationEntity = part5Delegate.decrypt(entity, healer, readRepairs)

    fun encrypt(
        entity: ProfileCorpusMessageEntity,
        healer: SensitivePersistenceSelfHealer,
    ): ProfileCorpusMessageEntity = part6Delegate.encrypt(entity, healer)

    fun decrypt(
        entity: ProfileCorpusMessageEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): ProfileCorpusMessageEntity = part6Delegate.decrypt(entity, healer, readRepairs)

    fun encrypt(
        entity: ProfileFindingsEntity,
        healer: SensitivePersistenceSelfHealer,
    ): ProfileFindingsEntity = part6Delegate.encrypt(entity, healer)

    fun decrypt(
        entity: ProfileFindingsEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): ProfileFindingsEntity = part6Delegate.decrypt(entity, healer, readRepairs)

    fun encrypt(
        entity: MessageCommittedInferencePromptEntity,
        healer: SensitivePersistenceSelfHealer,
    ): MessageCommittedInferencePromptEntity = part6Delegate.encrypt(entity, healer)

    fun decrypt(
        entity: MessageCommittedInferencePromptEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): MessageCommittedInferencePromptEntity = part6Delegate.decrypt(entity, healer, readRepairs)

    fun encrypt(
        entity: LibraryItemStateEntity,
        healer: SensitivePersistenceSelfHealer,
    ): LibraryItemStateEntity = part7Delegate.encrypt(entity, healer)

    fun decrypt(
        entity: LibraryItemStateEntity,
        healer: SensitivePersistenceSelfHealer,
        readRepairs: MutableList<SensitiveRoomReadRepair>? = null,
    ): LibraryItemStateEntity = part7Delegate.decrypt(entity, healer, readRepairs)
}
