package com.browntowndev.enclave.domain.model.inference.appendonly

/**
 * Append-only message log. [replaceTail] is reserved for compaction only.
 */
class AppendOnlyMessageLog {
    private val entries = mutableListOf<AppendOnlyMessage>()

    val size: Int
        get() = entries.size

    fun append(message: AppendOnlyMessage) {
        entries.add(message)
    }

    fun extend(messages: List<AppendOnlyMessage>) {
        entries.addAll(messages)
    }

    fun replaceTail(replacement: AppendOnlyMessage) {
        check(entries.isNotEmpty()) { "replaceTail requires a non-empty log" }
        entries[entries.lastIndex] = replacement
    }

    fun toMessages(): List<AppendOnlyMessage> = entries.toList()

    fun clear() {
        entries.clear()
    }
}
