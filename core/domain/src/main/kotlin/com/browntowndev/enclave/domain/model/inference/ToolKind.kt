package com.browntowndev.enclave.domain.model.inference

/**
 * What kind of tool a [ToolDefinition] is (ENC-985). The reflected declared
 * set on the [ToolDefinition] companion is filtered on this axis to build
 * the universes: [REAL] tools form `ALL_TOOLS`; [PSEUDO] tools (the legacy
 * single-call generation pseudo-tool) stay out of the chat universe and are
 * only reachable through generation scope.
 */
enum class ToolKind {
    REAL,
    PSEUDO,
}
