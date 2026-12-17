package com.browntowndev.enclave.domain.util

/**
 * Shared tool-discovery instruction text. Owned by domain because both
 * [ContextWindowPlanner] (token budgeting) and the prompt composer
 * (in :core:application) need the exact wording.
 */
object ToolDiscoveryInstruction {
    /**
     * Named discovery query for the CAC coding family (ENC-974). Interpolated into the
     * prompt composer's coding-tools hint and used by the tool-search battery, so the
     * hint's query and the battery-pinned query cannot drift. The exact wording is
     * pinned by a single literal assertion in `ToolDiscoveryInstructionTest`.
     */
    const val CODING_DISCOVERY_QUERY = "start a remote coding session in a sandbox environment"

    const val TEXT =
        "Tool routing: answer stable facts and ordinary questions directly. For current information or an explicit " +
            "web lookup, call web_search directly. Call tool_discovery_tool only to activate a hidden executable tool " +
            "needed for an action that no active tool can perform. It searches tool metadata, never facts or the web."
}
