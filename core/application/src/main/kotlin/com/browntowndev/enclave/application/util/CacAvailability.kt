package com.browntowndev.enclave.application.util

import com.browntowndev.enclave.application.port.repository.SettingsData

/**
 * CAC remote coding is usable only with both a daemon URL configured and
 * an MCP password stored (ENC-391). Single definition of the configured
 * rule; call sites must not re-derive the conjunction. Lives in its own
 * CAC-named file (ENC-390 review) instead of the search-skill file.
 */
fun SettingsData.isCacConfigured(): Boolean = cacConfig.isConfigured && cacPasswordPresent
