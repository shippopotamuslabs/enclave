package com.browntowndev.enclave.core.infrastructure.data.remote.telemetry

/**
 * Canonical stale-record horizon matching `functions/src/telemetry/staleOutboxFilter.ts`
 * (ENC-1291). Equal to Grafana Cloud Loki's default `reject_old_samples_max_age` (1w / 168h).
 * Records strictly older than `nowMs - STALE_RECORD_MAX_AGE_MS` are dropped with a
 * bounded-enum counter rather than re-stamped, preserving accurate incident timelines.
 */
const val STALE_RECORD_MAX_AGE_MS: Long = 7L * 24L * 60L * 60L * 1000L

/** Bounded-enum drop reasons for `enclave.telemetry.outbox.dropped`. */
enum class OutboxDropReason(
    val code: String,
) {
    STALE_PAST_LOKI_HORIZON("stale_past_loki_horizon"),
}

/** Bounded-enum drop sources for `enclave.telemetry.outbox.dropped`. */
enum class OutboxDropSource(
    val code: String,
) {
    CLIENT("client"),
}
