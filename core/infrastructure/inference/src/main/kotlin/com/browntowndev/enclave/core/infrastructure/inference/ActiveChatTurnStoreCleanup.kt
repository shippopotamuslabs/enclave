package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

internal const val TERMINAL_CLEANUP_DELAY_MS = 5 * 60 * 1000L

internal data class Entry(
    val flow: MutableStateFlow<AccumulatedMessages?> = MutableStateFlow(null),
    val mutex: Mutex = Mutex(),
)

internal fun emptySnapshot(assistantMessageId: com.browntowndev.enclave.domain.model.chat.MessageId): AccumulatedMessages =
    AccumulatedMessages(
        messages =
            mapOf(
                assistantMessageId to
                    MessageSnapshot(
                        messageId = assistantMessageId,
                        modelType = ModelType.DEFAULT,
                        content = "",
                        thinkingRaw = "",
                    ),
            ),
    )

internal class ActiveChatTurnStoreCleanup(
    private val entries: ConcurrentHashMap<ActiveChatTurnKey, Entry>,
    private val cleanupJobs: ConcurrentHashMap<ActiveChatTurnKey, Job>,
    private val cleanupScope: CoroutineScope,
    private val entryKeysVersion: MutableStateFlow<Int>,
    private val terminalSnapshots: ConcurrentHashMap<ActiveChatTurnKey, AccumulatedMessages> =
        ConcurrentHashMap(),
) {
    internal suspend fun retire(key: ActiveChatTurnKey) {
        cleanupJobs.remove(key)?.cancel()
        val entry = entries[key] ?: return
        entry.mutex.withLock {
            // Keep a terminal snapshot replayable (ENC-1194 chomp): a
            // watcher conflated away from the terminal emission would
            // otherwise suspend on flowOf(null) forever after retire.
            val terminal = entry.flow.value?.takeIf { it.isStoreTerminalSnapshot() }
            entry.flow.update { null }
            entries.remove(key, entry)
            if (terminal != null) {
                terminalSnapshots[key] = terminal
                cleanupScope.launch {
                    delay(TERMINAL_CLEANUP_DELAY_MS)
                    terminalSnapshots.remove(key, terminal)
                }
            }
            // Bump so observe() collectors re-resolve instead of staying
            // subscribed to the detached entry flow (ENC-1194 chomp).
            entryKeysVersion.update { it + 1 }
        }
    }

    internal fun scheduleTerminalCleanup(
        key: ActiveChatTurnKey,
        entry: Entry,
    ) {
        cleanupJobs.remove(key)?.cancel()
        cleanupJobs[key] =
            cleanupScope.launch {
                delay(TERMINAL_CLEANUP_DELAY_MS)
                entry.mutex.withLock {
                    if (entries[key] === entry && entry.flow.value.isStoreTerminalSnapshot()) {
                        entry.flow.update { null }
                        entries.remove(key, entry)
                        entryKeysVersion.update { it + 1 }
                    }
                }
                cleanupJobs.remove(key, coroutineContext[Job])
            }
    }
}
