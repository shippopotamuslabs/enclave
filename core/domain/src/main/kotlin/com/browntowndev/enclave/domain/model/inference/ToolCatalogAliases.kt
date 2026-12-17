package com.browntowndev.enclave.domain.model.inference

/**
 * Catalog alias normalization and collision validation (ENC-971).
 *
 * Single implementation shared by the FFI catalog generation (fail-fast at
 * generation time) and domain tests, so the two can never drift apart.
 */
object ToolCatalogAliases {
    fun normalize(name: String): String = name.lowercase().replace('-', '_').replace(' ', '_')

    fun validateAliasCollisions(definitions: List<ToolDefinition>) {
        val owners = HashMap<String, String>()
        definitions.forEach { definition -> owners.putIfAbsent(normalize(definition.name), definition.name) }
        definitions.forEach { definition ->
            definition.catalogAliases.forEach { alias ->
                require(normalize(alias) != normalize(definition.name)) {
                    "Tool '${definition.name}' catalog alias '$alias' collides with its own tool name"
                }
                val existing = owners.putIfAbsent(normalize(alias), definition.name)
                require(existing == null || existing == definition.name) {
                    "Catalog alias '$alias' for tool '${definition.name}' collides with tool '$existing'"
                }
            }
        }
    }
}
