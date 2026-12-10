package com.browntowndev.enclave.application.usecase.telemetry

import com.browntowndev.enclave.domain.model.telemetry.UsagePeriod
import com.browntowndev.enclave.domain.model.telemetry.UsageSpendSummary
import com.browntowndev.enclave.application.port.repository.InferenceTelemetryRepositoryPort
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

open class ObserveUsageSpendSummaryUseCase
    @Inject
    constructor(
        private val repository: InferenceTelemetryRepositoryPort,
    ) {
        open operator fun invoke(period: UsagePeriod): Flow<UsageSpendSummary> = repository.observeUsageSpendSummary(period)
    }
