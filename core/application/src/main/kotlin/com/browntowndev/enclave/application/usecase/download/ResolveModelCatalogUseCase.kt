package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.application.port.repository.ModelConfigFetcherPort
import javax.inject.Inject

class ResolveModelCatalogUseCase
    @Inject
    constructor(
        private val modelConfigFetcher: ModelConfigFetcherPort,
    ) {
        suspend operator fun invoke(): Result<ParsedModelCatalog> = modelConfigFetcher.getPersistedParsedCatalog()
    }
