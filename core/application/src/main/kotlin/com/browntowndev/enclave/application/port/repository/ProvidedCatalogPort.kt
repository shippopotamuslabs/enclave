package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import kotlinx.coroutines.flow.StateFlow

/**
 * Source of the Provided roster and its default-enabled set (ENC-1042).
 *
 * Remote Config is the single source of truth on both sides; the
 * production implementation lives in `:core:infrastructure:data`.
 * No Firebase types appear in this contract.
 */
interface ProvidedCatalogPort {
    /** The current Provided roster rows, in roster order. */
    val roster: StateFlow<List<ProvidedRosterModel>>

    /** Model ids the roster marks default-enabled (the seeding set). */
    val defaultEnabledModelIds: StateFlow<Set<String>>

    /** Fetches and activates the latest Remote Config values. */
    suspend fun refresh()

    /** Looks up one roster row by model id in the current snapshot. */
    fun findByModelId(modelId: String?): ProvidedRosterModel? =
        roster.value.firstOrNull { it.modelId == modelId }
}
