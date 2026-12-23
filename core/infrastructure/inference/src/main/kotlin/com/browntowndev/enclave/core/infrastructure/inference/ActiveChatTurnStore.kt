package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest
import com.browntowndev.enclave.domain.model.artifact.mergeArtifactGenerationRequests
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnSnapshotPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ActiveChatTurnStore
    @Inject
    constructor() : ActiveChatTurnSnapshotPort {
        private val entries = ConcurrentHashMap<ActiveChatTurnKey, Entry>()
        private val cleanupJobs = ConcurrentHashMap<ActiveChatTurnKey, Job>()
        // ENC-780: sanctioned per the rule's contract record - singleton store owns its cleanup scope for its lifetime.
        private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        override fun observe(key: ActiveChatTurnKey): Flow<AccumulatedMessages?> = entryFor(key).flow

        override suspend fun publish(
            key: ActiveChatTurnKey,
            snapshot: AccumulatedMessages,
        ) {
            val entry = entryFor(key)
            entry.mutex.withLock {
                entry.flow.update { current ->
                    val mergedMessages = current?.messages?.toMutableMap() ?: mutableMapOf()
                    snapshot.messages.forEach { (id, newSnapshot) ->
                        val existingSnapshot = current?.messages?.get(id)
                        mergedMessages[id] =
                            if (existingSnapshot == null) {
                                newSnapshot
                            } else {
                                existingSnapshot.mergeWith(newSnapshot)
                            }
                    }
                    snapshot.copy(messages = mergedMessages)
                }
                if (entry.flow.value.isTerminalSnapshot()) {
                    scheduleTerminalCleanup(key, entry)
                } else {
                    cleanupJobs.remove(key)?.cancel()
                }
            }
        }

        override suspend fun markWebSearchSourcesExtracted(
            key: ActiveChatTurnKey,
            urls: List<String>,
        ) {
            if (urls.isEmpty()) return

            val entry = entries[key] ?: return
            entry.mutex.withLock {
                entry.flow.update { current ->
                    current?.copy(
                        messages =
                            current.messages.mapValues { (_, snapshot) ->
                                snapshot.copy(
                                    webSearchSources =
                                        snapshot.webSearchSources.map { source ->
                                            if (source.url in urls) {
                                                source.copy(extracted = true)
                                            } else {
                                                source
                                            }
                                        },
                                )
                            },
                    )
                }
            }
        }

        override suspend fun attachArtifact(
            key: ActiveChatTurnKey,
            assistantMessageId: com.browntowndev.enclave.domain.model.chat.MessageId,
            artifact: com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest,
        ) {
            val entry = entryFor(key)
            entry.mutex.withLock {
                entry.flow.update { current ->
                    val activeSnapshot = current ?: emptySnapshot(assistantMessageId)
                    activeSnapshot.copy(
                        messages =
                            activeSnapshot.messages.mapValues { (id, snapshot) ->
                                if (id == assistantMessageId) {
                                    snapshot.copy(artifacts = snapshot.artifacts + artifact)
                                } else {
                                    snapshot
                                }
                            },
                    )
                }
            }
        }

        override suspend fun attachMedia(
            key: ActiveChatTurnKey,
            assistantMessageId: com.browntowndev.enclave.domain.model.chat.MessageId,
            mediaUris: List<String>,
            mediaIds: List<String>,
            mediaTypes: List<String>,
            prompts: List<String>,
        ) {
            val entry = entryFor(key)
            entry.mutex.withLock {
                entry.flow.update { current ->
                    val activeSnapshot = current ?: emptySnapshot(assistantMessageId)
                    activeSnapshot.copy(
                        messages =
                            activeSnapshot.messages.mapValues { (id, snapshot) ->
                                if (id == assistantMessageId) {
                                    val mergedMediums =
                                        snapshot.generatedMediums().mergeDistinct(
                                            generatedMediums(mediaUris, mediaIds, mediaTypes, prompts),
                                        )
                                    snapshot.copy(
                                        generatedMediaUris = mergedMediums.map { it.uri },
                                        generatedMediaAssetIds = mergedMediums.mapNotNull { it.assetId },
                                        generatedMediaTypes = mergedMediums.mapNotNull { it.type },
                                        generatedMediaPrompts = mergedMediums.mapNotNull { it.prompt },
                                    )
                                } else {
                                    snapshot
                                }
                            },
                    )
                }
            }
        }

        override suspend fun acknowledgeHandoff(key: ActiveChatTurnKey) {
            retire(key)
        }

        override suspend fun clear(key: ActiveChatTurnKey) {
            retire(key)
        }

        override suspend fun getSnapshot(key: ActiveChatTurnKey): AccumulatedMessages? = entries[key]?.flow?.value

        internal fun snapshotValue(key: ActiveChatTurnKey): AccumulatedMessages? = entries[key]?.flow?.value

        private fun entryFor(key: ActiveChatTurnKey): Entry = entries.computeIfAbsent(key) { Entry() }

        private fun emptySnapshot(assistantMessageId: com.browntowndev.enclave.domain.model.chat.MessageId): AccumulatedMessages =
            AccumulatedMessages(
                messages =
                    mapOf(
                        assistantMessageId to
                            MessageSnapshot(
                                messageId = assistantMessageId,
                                modelType = ModelType.FAST,
                                content = "",
                                thinkingRaw = "",
                            ),
                    ),
            )

        private suspend fun retire(key: ActiveChatTurnKey) {
            cleanupJobs.remove(key)?.cancel()
            val entry = entries[key] ?: return
            entry.mutex.withLock {
                entry.flow.update { null }
                entries.remove(key, entry)
            }
        }

        private fun scheduleTerminalCleanup(
            key: ActiveChatTurnKey,
            entry: Entry,
        ) {
            cleanupJobs.remove(key)?.cancel()
            cleanupJobs[key] =
                cleanupScope.launch {
                    delay(TERMINAL_CLEANUP_DELAY_MS)
                    entry.mutex.withLock {
                        if (entries[key] === entry && entry.flow.value.isTerminalSnapshot()) {
                            entry.flow.update { null }
                            entries.remove(key, entry)
                        }
                    }
                    cleanupJobs.remove(key, coroutineContext[Job])
                }
        }

        private data class Entry(
            val flow: MutableStateFlow<AccumulatedMessages?> = MutableStateFlow(null),
            val mutex: Mutex = Mutex(),
        )

        private companion object {
            private const val TERMINAL_CLEANUP_DELAY_MS = 5 * 60 * 1000L
        }
    }

private fun AccumulatedMessages?.isTerminalSnapshot(): Boolean =
    this != null &&
        messages.isNotEmpty() &&
        messages.values.all { snapshot ->
            snapshot.messageState == MessageState.COMPLETE
        }

private fun MessageSnapshot.mergeWith(incoming: MessageSnapshot): MessageSnapshot {
    val mergedArtifacts = mergeArtifactGenerationRequests(artifacts, incoming.artifacts)
    val mergedMediums = generatedMediums().mergeDistinct(incoming.generatedMediums())
    val mergedMediaUris = mergedMediums.map { it.uri }
    val mergedMediaAssetIds = mergedMediums.mapNotNull { it.assetId }
    val mergedMediaTypes = mergedMediums.mapNotNull { it.type }
    val mergedMediaPrompts = mergedMediums.mapNotNull { it.prompt }

    val merged =
        incoming.copy(
            artifacts = mergedArtifacts,
            generatedMediaUris = mergedMediaUris,
            generatedMediaAssetIds = mergedMediaAssetIds,
            generatedMediaTypes = mergedMediaTypes,
            generatedMediaPrompts = mergedMediaPrompts,
        )

    if (merged.isLiveSnapshot()) {
        return merged
    }

    return when {
        merged.matchesWith(
            other = this,
            artifacts = mergedArtifacts,
            media =
                GeneratedMediaLists(
                    uris = mergedMediaUris,
                    assetIds = mergedMediaAssetIds,
                    types = mergedMediaTypes,
                    prompts = mergedMediaPrompts,
                ),
        ) -> this
        else -> merged
    }
}

/** Active turn still streaming — presentation fields must not be pinned to a prior snapshot. */
private fun MessageSnapshot.isLiveSnapshot(): Boolean = !isComplete && messageState != MessageState.COMPLETE

// Media fields are index-aligned per URI (one type/prompt/id per URI, in order), so the
// quadruple is deduped jointly by URI: repeated types/prompts for distinct URIs survive
// and the four lists stay aligned. Ragged companion lists (shorter than URIs) unzip via
// mapNotNull at the call sites. First-seen entry wins, duplicates anywhere are dropped.
private data class GeneratedMedium(
    val uri: String,
    val assetId: String?,
    val type: String?,
    val prompt: String?,
)

private fun generatedMediums(
    uris: List<String>,
    assetIds: List<String>,
    types: List<String>,
    prompts: List<String>,
): List<GeneratedMedium> =
    uris.indices.map { index ->
        GeneratedMedium(
            uri = uris[index],
            assetId = assetIds.getOrNull(index),
            type = types.getOrNull(index),
            prompt = prompts.getOrNull(index),
        )
    }

private fun MessageSnapshot.generatedMediums(): List<GeneratedMedium> =
    generatedMediums(
        uris = generatedMediaUris,
        assetIds = generatedMediaAssetIds,
        types = generatedMediaTypes,
        prompts = generatedMediaPrompts,
    )

private fun List<GeneratedMedium>.mergeDistinct(incoming: List<GeneratedMedium>): List<GeneratedMedium> =
    (this + incoming).distinctBy { it.uri }

/** Index-aligned generated-media lists compared as one snapshot slice (ENC-936 grouping). */
private data class GeneratedMediaLists(
    val uris: List<String>,
    val assetIds: List<String>,
    val types: List<String>,
    val prompts: List<String>,
)

private fun MessageSnapshot.matchesWith(
    other: MessageSnapshot,
    artifacts: List<ArtifactGenerationRequest>,
    media: GeneratedMediaLists,
): Boolean =
    listOf(
        messageId == other.messageId,
        modelType == other.modelType,
        content == other.content,
        thinkingRaw == other.thinkingRaw,
        thinkingDurationSeconds == other.thinkingDurationSeconds,
        thinkingStartTime == other.thinkingStartTime,
        thinkingEndTime == other.thinkingEndTime,
        isComplete == other.isComplete,
        messageState == other.messageState,
        pipelineStep == other.pipelineStep,
        webSearchSources == other.webSearchSources,
        artifacts == other.artifacts,
        media.uris == other.generatedMediaUris,
        media.assetIds == other.generatedMediaAssetIds,
        media.types == other.generatedMediaTypes,
        media.prompts == other.generatedMediaPrompts,
        transcriptSegments == other.transcriptSegments,
    ).all { it }
