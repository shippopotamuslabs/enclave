package com.browntowndev.enclave.domain.model.cac

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CacToolSoftFailureTest {
    @Test
    fun `session gone maps to no active session without the session id`() {
        val failure = cacSoftFailureFor(CacRemoteException.SessionGone("session-1"))

        assertEquals(CacToolErrorCode.NO_ACTIVE_CODING_SESSION, failure.code)
        assertTrue(failure.message.contains("start_coding_session"))
        assertFalse(failure.message.contains("session-1"))
    }

    @Test
    fun `daemon error text passes through verbatim`() {
        val failure = cacSoftFailureFor(CacRemoteException.DaemonError("Text not found in a.txt"))

        assertEquals(CacToolErrorCode.CODING_DAEMON_ERROR, failure.code)
        assertEquals("Text not found in a.txt", failure.message)
    }

    @Test
    fun `unauthorized maps to cac unauthorized naming the rejected session`() {
        val failure = cacSoftFailureFor(CacRemoteException.Unauthorized)

        assertEquals("cac_unauthorized", failure.code.code)
        assertTrue(failure.message.contains("rejected the app's session"))
        assertFalse(failure.message.lowercase().contains("sign in"))
    }

    @Test
    fun `no soft-failure message instructs a nonexistent action`() {
        val forbidden =
            listOf(
                "sign in again",
                "sign-in again",
                "sign in to cac",
                "sign in to remote coding",
                "sign into cac",
                "reconnect to cac",
                "reconnect the daemon",
            )
        val failures =
            CacToolErrorCode.entries.map { CacToolSoftFailure(it) } +
                listOf(
                    cacSoftFailureFor(CacRemoteException.SessionGone("session-1")),
                    cacSoftFailureFor(CacRemoteException.TransportIo()),
                    cacSoftFailureFor(CacRemoteException.Unreachable()),
                )
        for (failure in failures) {
            val lower = failure.message.lowercase()
            for (phrase in forbidden) {
                assertFalse(lower.contains(phrase), "${failure.code.code} message must not contain '$phrase': ${failure.message}")
            }
        }
    }

    @Test
    fun `unreachable and transport failures map to cac unreachable`() {
        assertEquals("cac_unreachable", cacSoftFailureFor(CacRemoteException.Unreachable()).code.code)
        assertEquals("cac_unreachable", cacSoftFailureFor(CacRemoteException.TransportIo()).code.code)
    }

    @Test
    fun `invalid url and non-mcp endpoint map to cac invalid configuration`() {
        assertEquals("cac_invalid_configuration", cacSoftFailureFor(CacRemoteException.InvalidUrl).code.code)
        assertEquals("cac_invalid_configuration", cacSoftFailureFor(CacRemoteException.NotMcpEndpoint).code.code)
    }

    @Test
    fun `not configured maps to cac not configured`() {
        assertEquals("cac_not_configured", cacSoftFailureFor(CacRemoteException.NotConfigured).code.code)
    }
}
