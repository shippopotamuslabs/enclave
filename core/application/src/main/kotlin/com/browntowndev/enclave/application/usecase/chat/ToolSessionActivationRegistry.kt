package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolSearchThresholds
import com.browntowndev.enclave.application.port.inference.MonotonicToolActivationPort
import com.browntowndev.enclave.application.port.inference.NoopMonotonicToolActivationPort

/**
 * Single append-only activation registry for one inference host session.
 *
 * - **API (RustLoop):** reset at each [seedTurn] from preparer [GenerationOptions.activeTools].
 * - **LiteRT:** seeded each [getConversation] from preparer ∪ prior in-engine discoveries.
 *
 * Provider wire names and LiteRT native tool providers both read [orderedActiveNames].
 * [applySearchActivations] persists to [MonotonicToolActivationPort] when [chatId] is set.
 */
class ToolSessionActivationRegistry(
    private val monotonicToolActivation: MonotonicToolActivationPort = NoopMonotonicToolActivationPort,
    private val onActiveNamesUpdated: (List<String>) -> Unit = {},
    private val onSearchDiscoveredNewTools: () -> Unit = {},
) {
    private val orderedNames = ArrayList<String>()

    fun orderedActiveNames(): List<String> = synchronized(orderedNames) { orderedNames.toList() }

    fun activeNameSet(): Set<String> = synchronized(orderedNames) { orderedNames.toSet() }

    /** Replaces registry with [preloadNames] (typically preparer active tools for this turn). */
    fun seedTurn(preloadNames: Collection<String>) {
        val updated =
            synchronized(orderedNames) {
                orderedNames.clear()
                preloadNames.forEach { addUnique(it) }
                orderedNames.toList()
            }
        onActiveNamesUpdated(updated)
    }

    /** Merges [preloadNames] with any names already in the registry (LiteRT cross-turn in engine). */
    fun seedTurnPreservingDiscovered(preloadNames: Collection<String>) {
        val updated =
            synchronized(orderedNames) {
                val preserved = orderedNames.toList()
                orderedNames.clear()
                (preloadNames + preserved).forEach { addUnique(it) }
                orderedNames.toList()
            }
        onActiveNamesUpdated(updated)
    }

    fun applySearchActivations(
        activatedNames: List<String>,
        chatId: ChatId?,
    ): List<String> {
        if (activatedNames.isEmpty()) return orderedActiveNames()
        var changed = false
        val persistedNames = mutableListOf<String>()
        val expandedNames = expandCodingFamily(activatedNames)
        val updated =
            synchronized(orderedNames) {
                expandedNames.forEach { name ->
                    if (orderedNames.size >= ToolSearchThresholds.MAX_ACTIVATED_TOOLS_PER_SESSION) return@forEach
                    if (addUnique(name)) {
                        changed = true
                        persistedNames += name
                    }
                }
                orderedNames.toList()
            }
        chatId?.let { id ->
            if (persistedNames.isNotEmpty()) {
                monotonicToolActivation.recordActivation(id, persistedNames.toSet())
            }
        }
        if (changed) {
            onActiveNamesUpdated(updated)
            onSearchDiscoveredNewTools()
        }
        return updated
    }

    /**
     * ENC-974 whole-family end state: discovering any coding tool activates the full CAC
     * family (matched names first, then the remaining family in [ToolDefinition.CODING_TOOL_NAMES]
     * order) so a discovered `start_coding_session` never leaves its siblings hidden. The
     * per-session cap in [applySearchActivations] still applies — overflow stays
     * re-discoverable. Non-coding activations pass through unchanged.
     */
    private fun expandCodingFamily(activatedNames: List<String>): List<String> {
        if (activatedNames.none { it in CODING_TOOL_NAME_SET }) return activatedNames
        val matched = activatedNames.toSet()
        return activatedNames + ToolDefinition.CODING_TOOL_NAMES.filterNot { it in matched }
    }

    private fun addUnique(name: String): Boolean {
        if (name in orderedNames) return false
        orderedNames.add(name)
        return true
    }

    private companion object {
        val CODING_TOOL_NAME_SET: Set<String> = ToolDefinition.CODING_TOOL_NAMES.toSet()
    }
}
