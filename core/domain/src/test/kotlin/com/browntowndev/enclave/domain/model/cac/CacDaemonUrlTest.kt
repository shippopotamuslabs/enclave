package com.browntowndev.enclave.domain.model.cac

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

@DisplayName("CacDaemonUrl normalization")
class CacDaemonUrlTest {
    @Test
    fun `url normalization appends mcp path to a base url`() {
        assertEquals("https://daemon.example.com/mcp", normalizeCacMcpUrl("https://daemon.example.com"))
        assertEquals("https://daemon.example.com/mcp", normalizeCacMcpUrl("https://daemon.example.com/"))
        assertEquals("https://daemon.example.com/mcp", normalizeCacMcpUrl("  https://daemon.example.com/mcp  "))
        assertEquals("https://daemon.example.com:8734/mcp", normalizeCacMcpUrl("https://daemon.example.com:8734"))
    }

    @Test
    fun `url normalization rejects http userinfo query and fragment`() {
        assertThrows<CacRemoteException.InvalidUrl> { normalizeCacMcpUrl("http://daemon.example.com:8734") }
        assertThrows<CacRemoteException.InvalidUrl> { normalizeCacMcpUrl("https://user:pass@daemon.example.com") }
        assertThrows<CacRemoteException.InvalidUrl> { normalizeCacMcpUrl("https://daemon.example.com?token=x") }
        assertThrows<CacRemoteException.InvalidUrl> { normalizeCacMcpUrl("https://daemon.example.com#frag") }
        assertThrows<CacRemoteException.InvalidUrl> { normalizeCacMcpUrl("not a url") }
        assertThrows<CacRemoteException.InvalidUrl> { normalizeCacMcpUrl("") }
        assertThrows<CacRemoteException.InvalidUrl> { normalizeCacMcpUrl("https:daemon.example.com") }
    }

    @Test
    fun `url normalization preserves the configured url verbatim apart from the mcp suffix`() {
        assertEquals("HTTPS://daemon.example.com/mcp", normalizeCacMcpUrl("HTTPS://daemon.example.com"))
        assertEquals("https://daemon.example.com:443/mcp", normalizeCacMcpUrl("https://daemon.example.com:443"))
        assertEquals("https://daemon.example.com/base/mcp", normalizeCacMcpUrl("https://daemon.example.com/base"))
    }
}
