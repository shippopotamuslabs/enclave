package com.browntowndev.enclave.core.docgen

import com.browntowndev.enclave.domain.model.inference.DynamicToolSchemaProvider
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owning-module initializer for [ToolDefinition.schemaProvider] (ENC-786):
 * the docgen module supplies the dynamic schema provider, so it also owns
 * registering it, instead of the app shell assigning the static directly.
 */
@Singleton
class ToolDefinitionSchemaProviderInitializer
    @Inject
    constructor(
        private val schemaProvider: DynamicToolSchemaProvider,
    ) {
        fun install() {
            ToolDefinition.schemaProvider = schemaProvider
        }
    }
