package com.browntowndev.enclave.domain.model.cac

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CacWorkspacePathTest {
    @Test
    fun `relative workspace paths are valid`() {
        listOf("a.kt", "src/main.txt", "./a.kt", "a..b/c.kt", ".hidden/file").forEach { path ->
            assertNull(cacWorkspacePathRejectionReason(path), "path: " + path)
        }
    }

    @Test
    fun `blank path is rejected`() {
        assertEquals("path must not be blank", cacWorkspacePathRejectionReason(""))
        assertEquals("path must not be blank", cacWorkspacePathRejectionReason("   "))
    }

    @Test
    fun `absolute paths are rejected`() {
        assertEquals("absolute paths are not allowed", cacWorkspacePathRejectionReason("/etc/passwd"))
        assertEquals("absolute paths are not allowed", cacWorkspacePathRejectionReason("C:\\win\\x.kt"))
        assertEquals("absolute paths are not allowed", cacWorkspacePathRejectionReason("c:/win/x.kt"))
    }

    @Test
    fun `parent-directory segments are rejected`() {
        listOf("../secret", "a/../../b", "a\\..\\b", "..").forEach { path ->
            val reason = cacWorkspacePathRejectionReason(path)
            assertTrue(reason?.contains("must not contain '..'") == true, "path: " + path + " reason: " + reason)
        }
    }
}
