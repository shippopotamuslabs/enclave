package com.browntowndev.enclave.core.infrastructure.data.repository

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Gate shim decisions (ENC-1096); live WebView load needs a device. */
class LivingPublishGateImplTest {
    @Test
    fun `shim inserts after doctype and prepends without one`() {
        val withDoctype = withGateBridge("<!DOCTYPE html><html></html>", """{"met":true}""")
        assertTrue(withDoctype.startsWith("<!DOCTYPE html><script>window.__cacGateErrors="))
        val without = withGateBridge("<html></html>", """{"met":true}""")
        assertTrue(without.startsWith("<script>window.__cacGateErrors="))
    }

    @Test
    fun `shim seeds migrated state and error collectors`() {
        val shimmed = withGateBridge("<html></html>", """{"met":true}""")
        assertTrue(shimmed.contains("window.__cacGateState"))
        assertTrue(shimmed.contains("met"))
        assertTrue(shimmed.contains("unhandledrejection"))
        assertTrue(shimmed.contains("console.error"))
    }
}
