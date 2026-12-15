package com.browntowndev.enclave.core.docgen

import com.browntowndev.enclave.application.port.cloud.CloudDocumentExtractorPort
import com.browntowndev.enclave.application.port.docgen.DocumentGeneratorPort
import com.browntowndev.enclave.application.port.docgen.DocumentValidationPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.inference.DynamicToolSchemaProvider
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DocGenModule {
    @Provides
    @Singleton
    fun provideDocumentValidationPort(): DocumentValidationPort = RustDocumentValidationAdapter()

    @Provides
    @Singleton
    fun provideCloudDocumentExtractorPort(adapter: LocalDocumentExtractorAdapter): CloudDocumentExtractorPort = adapter

    @Provides
    @Singleton
    fun provideDocumentGeneratorPort(loggingPort: LoggingPort): DocumentGeneratorPort = LocalDocumentGeneratorAdapter(loggingPort)

    @Provides
    @Singleton
    fun provideDynamicToolSchemaProvider(): DynamicToolSchemaProvider =
        RustDocGenSchemaProvider().also { provider ->
            // ENC-786: construction IS the registration. This provider is a
            // singleton, so the static is assigned exactly once, when
            // EnclaveApplication's field injection forces construction
            // during onCreate, before any ToolDefinition consumer runs.
            ToolDefinition.schemaProvider = provider
        }
}
