package com.browntowndev.enclave.feature.chat.components.messagebubble

import com.browntowndev.enclave.core.ui.util.plainTextClipData
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class PlainTextClipDataTest {
    @Test
    fun plainTextClipData_usesStableLabel() {
        val clipData = plainTextClipData("Enclave Response", "hello")

        assertEquals("Enclave Response", clipData.description.label.toString())
        assertEquals("hello", clipData.getItemAt(0).text.toString())
    }
}
