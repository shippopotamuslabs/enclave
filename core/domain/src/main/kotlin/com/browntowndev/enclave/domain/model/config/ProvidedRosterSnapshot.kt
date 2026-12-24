package com.browntowndev.enclave.domain.model.config

/**
 * One atomic snapshot of the Provided roster plus its default-enabled
 * set (ENC-1042). The single [ProvidedRosterSnapshot] replaces two
 * separate flows so readers never observe a roster paired with a
 * stale default-enabled set.
 */
data class ProvidedRosterSnapshot(
    val roster: List<ProvidedRosterModel> = emptyList(),
    val defaultEnabledModelIds: Set<String> = emptySet(),
)
