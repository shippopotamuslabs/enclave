package com.browntowndev.enclave.application.util

import com.browntowndev.enclave.domain.model.settings.SearchProvider
import com.browntowndev.enclave.application.port.repository.SettingsData

/**
 * Whether search-related tools are configured (toggle on and API key present).
 * Used so the model is never told a search backend exists when it cannot run.
 */
fun SettingsData.isWebSearchSkillConfigured(): Boolean {
    if (!searchEnabled) return false
    return when (searchProvider) {
        SearchProvider.TAVILY -> tavilyKeyPresent
        SearchProvider.EXA -> exaKeyPresent
    }
}

fun SettingsData.isXSearchSkillConfigured(): Boolean = xSearchEnabled && xApiKeyPresent

/**
 * CAC remote coding is usable only with both a daemon URL configured and
 * an MCP password stored (ENC-391). Single definition of the configured
 * rule; call sites must not re-derive the conjunction.
 */
fun SettingsData.isCacConfigured(): Boolean = cacConfig.isConfigured && cacPasswordPresent
