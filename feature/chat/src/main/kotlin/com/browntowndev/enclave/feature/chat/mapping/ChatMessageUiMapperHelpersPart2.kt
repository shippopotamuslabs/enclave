package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.domain.util.formatTimeOfDay

internal fun formatTimestamp(timestamp: Long?): String {
    if (timestamp == null || timestamp == 0L) return ""
    return formatTimeOfDay(timestamp)
}
