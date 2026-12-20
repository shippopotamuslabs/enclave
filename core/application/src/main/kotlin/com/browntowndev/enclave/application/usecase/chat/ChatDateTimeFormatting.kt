package com.browntowndev.enclave.application.usecase.chat

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Shared "Sent at" timestamp for chat inference metadata (ENC-791).
 *
 * Single home for the formatter copies that lived in
 * [ChatHistoryRehydrator] and [ChatInferenceRequestPreparer]: both
 * rendered epoch millis as "EEEE, MMMM d, yyyy 'at' h:mm a" in the
 * system zone and the default locale. The formatter is built per call
 * so zone and locale are read at use time, exactly as the per-instance
 * copies read them at construction time for any stable default.
 */
internal fun formatSentAtTimestamp(epochMilli: Long): String =
    DateTimeFormatter
        .ofPattern("EEEE, MMMM d, yyyy 'at' h:mm a")
        .withZone(ZoneId.systemDefault())
        .withLocale(Locale.getDefault())
        .format(Instant.ofEpochMilli(epochMilli))
