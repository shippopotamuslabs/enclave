package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.config.ProvidedRosterSnapshot
import kotlinx.coroutines.flow.StateFlow

/**
 * Source of the Provided roster and its default-enabled set (ENC-1042).
 *
 * Remote Config is the single source of truth on both sides; the
 * production implementation lives in `:core:infrastructure:data`.
 * No Firebase types appear in this contract. The roster and the
 * default-enabled set travel in one atomic [ProvidedRosterSnapshot]
 * so consumers never read a mismatched pair.
 */
interface ProvidedCatalogPort {
    /** The current Provided roster snapshot, in roster order. */
    val snapshot: StateFlow<ProvidedRosterSnapshot>

    /** Fetches and activates the latest Remote Config values. */
    suspend fun refresh()

    /** Looks up one roster row by model id in the current snapshot. */
    fun findByModelId(modelId: String?): ProvidedRosterModel? =
        snapshot.value.roster.firstOrNull { it.modelId == modelId }
}
