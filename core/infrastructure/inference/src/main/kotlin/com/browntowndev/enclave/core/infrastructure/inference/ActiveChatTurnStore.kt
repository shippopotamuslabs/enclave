package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnSnapshotPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

// ENC-1196 (TooManyFunctions, 12 functions): Cohesive port surface; the port contract cannot shrink without changing the API.; grouping rejected: extracting the by-message lookup would scatter this cohesive surface.
@Suppress("TooManyFunctions")
@Singleton
class ActiveChatTurnStore
    @Inject
    constructor(
        private val loggingPort: com.browntowndev.enclave.core.logging.LoggingPort,
    ) : ActiveChatTurnSnapshotPort {
        private val entries = ConcurrentHashMap<ActiveChatTurnKey, Entry>()
        // Last terminal snapshot per retired key, replayed to collectors
        // that subscribed before retire-on-sight detached the entry, so a
        // watcher that missed the terminal emission (conflation) still
        // resolves (ENC-1194 chomp). Evicted after TERMINAL_CLEANUP_DELAY_MS.
        private val terminalSnapshots = ConcurrentHashMap<ActiveChatTurnKey, AccumulatedMessages>()
        private val entryKeysVersion = MutableStateFlow(0)
        private val cleanupJobs = ConcurrentHashMap<ActiveChatTurnKey, Job>()
        // ENC-780: sanctioned per the rule's contract record - singleton store owns its cleanup scope for its lifetime.
        private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private val cleanup =
            ActiveChatTurnStoreCleanup(
                entries = entries,
                cleanupJobs = cleanupJobs,
                cleanupScope = cleanupScope,
                entryKeysVersion = entryKeysVersion,
                terminalSnapshots = terminalSnapshots,
            )

        // Re-resolve the current entry on every entryKeysVersion bump
        // (ENC-1194 chomp): retire detaches the old entry and the terminal
        // publish creates a new one, so capturing one entry's flow would
        // leave collectors (e.g. the background-completion watcher)
        // suspended on a detached flow forever.
        @OptIn(ExperimentalCoroutinesApi::class)
        override fun observe(key: ActiveChatTurnKey): Flow<AccumulatedMessages?> =
            entryKeysVersion
                .flatMapLatest {
                    entries[key]?.flow ?: flowOf(terminalSnapshots[key])
                }.distinctUntilChanged()

        override suspend fun publish(
            key: ActiveChatTurnKey,
            snapshot: AccumulatedMessages,
        ) {
            val entry = entryFor(key)
            entry.mutex.withLock {
                // E18 (ENC-1194 slice D): a late non-terminal publish for a
                // terminal key is dropped and logged, never merged back.
                if (entry.flow.value.isTerminalSnapshot() && !snapshot.isTerminalSnapshot()) {
                    logDrop("publish", key, null)
                    return@withLock
                }
                // ENC-1214: publish is a whole-value replace. TurnSession
                // is the sole live publisher and projectAll() already
                // carries every message, so no field merge happens here.
                val guarded = preserveTerminalMessages(key, entry.flow.value, snapshot)
                entry.flow.update { guarded }
                if (entry.flow.value.isTerminalSnapshot()) {
                    cleanup.scheduleTerminalCleanup(key, entry)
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
                if (entry.flow.value.isTerminalSnapshot()) {
                    logDrop("markWebSearchSourcesExtracted", key, null)
                    return@withLock
                }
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
                if (isTerminalFor(entry.flow.value, assistantMessageId)) {
                    logDrop("attachArtifact", key, assistantMessageId)
                    return@withLock
                }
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
                if (isTerminalFor(entry.flow.value, assistantMessageId)) {
                    logDrop("attachMedia", key, assistantMessageId)
                    return@withLock
                }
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

        override suspend fun clear(key: ActiveChatTurnKey) {
            cleanup.retire(key)
        }

        override suspend fun clearForMessage(
            chatId: com.browntowndev.enclave.domain.model.chat.ChatId,
            messageId: com.browntowndev.enclave.domain.model.chat.MessageId,
        ) {
            val holderKey =
                entries.entries
                    .firstOrNull { (entryKey, entry) ->
                        entryKey.chatId == chatId && entry.flow.value?.messages?.containsKey(messageId) == true
                    }?.key ?: return
            cleanup.retire(holderKey)
        }

        override suspend fun getSnapshot(key: ActiveChatTurnKey): AccumulatedMessages? = entries[key]?.flow?.value

        override suspend fun getSnapshotForMessage(
            chatId: com.browntowndev.enclave.domain.model.chat.ChatId,
            messageId: com.browntowndev.enclave.domain.model.chat.MessageId,
        ): AccumulatedMessages? =
            entries.entries
                .filter { (key, _) -> key.chatId == chatId }
                .mapNotNull { (_, entry) -> entry.flow.value }
                .firstOrNull { it.messages.containsKey(messageId) }

        @OptIn(ExperimentalCoroutinesApi::class)
        override fun observeForMessage(
            chatId: com.browntowndev.enclave.domain.model.chat.ChatId,
            messageId: com.browntowndev.enclave.domain.model.chat.MessageId,
        ): Flow<AccumulatedMessages?> =
            entryKeysVersion
                .flatMapLatest {
                    val flows =
                        entries.entries
                            .filter { (key, _) -> key.chatId == chatId }
                            .map { (_, entry) -> entry.flow }
                    if (flows.isEmpty()) {
                        flowOf(
                            terminalSnapshots.entries
                                .firstOrNull { (entryKey, snapshot) ->
                                    entryKey.chatId == chatId && snapshot.messages.containsKey(messageId)
                                }?.value,
                        )
                    } else {
                        combine(flows) { values ->
                            values.firstOrNull { it?.messages?.containsKey(messageId) == true }
                        }
                    }
                }.distinctUntilChanged()

        internal fun snapshotValue(key: ActiveChatTurnKey): AccumulatedMessages? = entries[key]?.flow?.value

        // E18: out-of-band attaches after a terminal publish are dropped
        // and logged; the closed transition table in TurnSession drops
        // driver events the same way. A terminal target message counts
        // as terminal even while council siblings are still active.
        private fun isTerminalFor(
            snapshot: AccumulatedMessages?,
            assistantMessageId: com.browntowndev.enclave.domain.model.chat.MessageId,
        ): Boolean =
            snapshot?.messages?.get(assistantMessageId)?.messageState?.isTerminal == true

        // ENC-1214 guard: a terminal message never regresses to a live
        // snapshot and never vanishes from a partial publish (council
        // siblings keep publishing whole-value snapshots while one
        // settles). Returns the incoming instance untouched when no
        // terminal message needs preserving.
        private fun preserveTerminalMessages(
            key: ActiveChatTurnKey,
            current: AccumulatedMessages?,
            incoming: AccumulatedMessages,
        ): AccumulatedMessages {
            var preserved: MutableMap<MessageId, MessageSnapshot>? = null
            current?.messages?.forEach { (id, existing) ->
                if (!existing.messageState.isTerminal) return@forEach
                val next = incoming.messages[id]
                if (next == null || !next.messageState.isTerminal) {
                    val target = preserved ?: incoming.messages.toMutableMap().also { preserved = it }
                    target[id] = existing
                    logDrop("publish", key, id)
                }
            }
            return preserved?.let { incoming.copy(messages = it) } ?: incoming
        }

        private fun logDrop(
            op: String,
            key: ActiveChatTurnKey,
            assistantMessageId: com.browntowndev.enclave.domain.model.chat.MessageId?,
        ) {
            loggingPort.warning(
                "ActiveChatTurnStore",
                "dropped $op for terminal key chat=${key.chatId.value} " +
                    "assistant=${key.assistantMessageId.value} target=${assistantMessageId?.value}",
            )
        }

        private fun entryFor(key: ActiveChatTurnKey): Entry {
            var created = false
            val entry =
                entries.computeIfAbsent(key) {
                    created = true
                    Entry()
                }
            if (created) entryKeysVersion.update { it + 1 }
            return entry
        }

    }

internal fun AccumulatedMessages?.isTerminalSnapshot(): Boolean =
    this != null &&
        messages.isNotEmpty() &&
        messages.values.all { snapshot ->
            snapshot.messageState.isTerminal
        }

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


