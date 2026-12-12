package com.browntowndev.enclave.domain.model.inference

/**
 * Plain Kotlin tool-semantics metadata carried by [ToolDefinition] (ENC-701).
 *
 * This is the single hand-maintained source for what used to live in the
 * bundled semantics/catalog JSON resources. Domain holds plain values only:
 * translation to each consumer's wire shape (Rust `agent_core` FFI records)
 * happens in `:core:infrastructure:agent` boundary mappers, which validate
 * fail-fast (repair canonical must be a schema property, alias must not
 * collide with a real property, referenced tool names must resolve).
 */
data class ToolParameterAlias(
    val alias: String,
    val canonical: String,
)

sealed class ToolSpecialValueRepair {
    data class ScalarToArray(
        val source: String,
        val target: String,
    ) : ToolSpecialValueRepair()

    data class StripLeadingBracketFromArrayStrings(
        val field: String,
    ) : ToolSpecialValueRepair()

    data class ValidateStringifiedJsonArray(
        val field: String,
    ) : ToolSpecialValueRepair()
}

data class ToolArgumentRepairs(
    val aliases: List<ToolParameterAlias> = emptyList(),
    val specialValues: List<ToolSpecialValueRepair> = emptyList(),
) {
    val isEmpty: Boolean
        get() = aliases.isEmpty() && specialValues.isEmpty()
}

data class ToolResultPolicy(
    val spillStoredCopyOnly: Boolean = false,
    val skipResultTruncation: Boolean = false,
    val preserveInMicroCompaction: Boolean = false,
)

/**
 * A catalog schema-default value in plain Kotlin form. The infrastructure
 * boundary mapper encodes it to the JSON text the Rust FFI record carries
 * per default entry.
 */
sealed class ToolDefaultValue {
    data class Text(
        val value: String,
    ) : ToolDefaultValue()

    data class Flag(
        val value: Boolean,
    ) : ToolDefaultValue()

    data object EmptyList : ToolDefaultValue()
}
