package com.browntowndev.enclave.domain.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ToolDiscoveryInstructionTest {
    // The single literal pin for the ENC-974 coding discovery query: every other
    // consumer (prompt hint, search battery, tests) references
    // ToolDiscoveryInstruction.CODING_DISCOVERY_QUERY. Changing the wording is a
    // deliberate edit here plus a battery re-check that the query still resolves
    // to start_coding_session.
    @Test
    fun `coding discovery query wording is pinned`() {
        assertEquals(
            "start a remote coding session in a sandbox environment",
            ToolDiscoveryInstruction.CODING_DISCOVERY_QUERY,
        )
    }
}
