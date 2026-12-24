package com.browntowndev.enclave.application.usecase.provided

import com.browntowndev.enclave.application.port.repository.ProvidedCatalogPort
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject

/** One snapshot of the Provided roster plus its default-enabled set. */
data class ProvidedRosterData(
    val roster: List<ProvidedRosterModel> = emptyList(),
    val defaultEnabledModelIds: Set<String> = emptySet(),
)

/**
 * Observes the Provided roster and default-enabled set (ENC-1042).
 *
 * ENC-1043 seam: the live-catalog surface will merge its rows into
 * this snapshot here, so consumers keep reading one roster source.
 */
class ObserveProvidedRosterUseCase
    @Inject
    constructor(
        private val providedCatalogPort: ProvidedCatalogPort,
    ) {
        operator fun invoke(): Flow<ProvidedRosterData> =
            combine(
                providedCatalogPort.roster,
                providedCatalogPort.defaultEnabledModelIds,
            ) { roster, defaultEnabledModelIds ->
                ProvidedRosterData(
                    roster = roster,
                    defaultEnabledModelIds = defaultEnabledModelIds,
                )
            }

        /** The current snapshot without collecting the flow. */
        fun current(): ProvidedRosterData =
            ProvidedRosterData(
                roster = providedCatalogPort.roster.value,
                defaultEnabledModelIds = providedCatalogPort.defaultEnabledModelIds.value,
            )

        /** Refreshes the roster from Remote Config. */
        suspend fun refresh() {
            providedCatalogPort.refresh()
        }
    }
