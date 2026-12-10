package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.usecase.modelconfig.GetLocalModelAssetsUseCase
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import javax.inject.Inject

open class GetRestorableLocalModelsUseCase
    @Inject
    constructor(
        private val getLocalModelAssetsUseCase: GetLocalModelAssetsUseCase,
    ) {
        open suspend operator fun invoke(): List<LocalModelAsset> = getLocalModelAssetsUseCase.getSoftDeletedModels()
    }
