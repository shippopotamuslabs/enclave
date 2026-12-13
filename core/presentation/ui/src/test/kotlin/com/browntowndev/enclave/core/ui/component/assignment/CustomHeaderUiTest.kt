package com.browntowndev.enclave.core.ui.component.assignment

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test

class CustomHeaderUiTest {
    @Test
    fun `distinct headers get distinct stable ids`() {
        val first = CustomHeaderUi("X-Trace", "on")
        val second = CustomHeaderUi("X-Trace", "on")

        assertNotEquals(first.id, second.id)
        assertNotEquals(CustomHeaderUi().id, CustomHeaderUi().id)
    }

    @Test
    fun `editing key or value preserves the stable id`() {
        val header = CustomHeaderUi("X-Trace", "on")

        assertEquals(header.id, header.copy(key = "X-Region").id)
        assertEquals(header.id, header.copy(value = "eu").id)
    }
}
