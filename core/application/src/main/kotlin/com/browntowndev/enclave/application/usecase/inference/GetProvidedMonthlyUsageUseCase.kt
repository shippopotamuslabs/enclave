package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.application.port.inference.ProvidedMonthlyUsagePort
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsageResult
import javax.inject.Inject

/** Current-month Provided-pool usage for the signed-in user (ENC-1155). */
open class GetProvidedMonthlyUsageUseCase
    @Inject
    constructor(
        private val providedMonthlyUsagePort: ProvidedMonthlyUsagePort,
    ) {
        open suspend operator fun invoke(): ProvidedMonthlyUsageResult = providedMonthlyUsagePort.monthlyUsage()
    }
