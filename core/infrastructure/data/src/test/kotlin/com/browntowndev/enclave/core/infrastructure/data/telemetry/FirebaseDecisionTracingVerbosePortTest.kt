@file:Suppress("ForbiddenMockKInTests") // FirebaseRemoteConfig has no JVM fake in this module (ENC-28 pattern).

package com.browntowndev.enclave.core.infrastructure.data.telemetry

import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class FirebaseDecisionTracingVerbosePortTest {
    @Test
    fun `verbose stays disabled when getBoolean throws`() {
        val remoteConfig = mockk<FirebaseRemoteConfig>(relaxed = true)
        every { remoteConfig.getBoolean("decision_tracing_verbose") } throws RuntimeException("rc down")

        val port = FirebaseDecisionTracingVerbosePort(remoteConfig)

        assertFalse(port.isVerboseEnabled())
    }
}
