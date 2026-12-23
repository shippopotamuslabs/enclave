package com.browntowndev.enclave.core.ui.theme

import androidx.compose.foundation.shape.CornerSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class EnclaveTokensTest {
    @Test
    fun tokens_keepSharedMetricValues() {
        // ENC-1050: shared metrics re-homed here with values unchanged.
        assertEquals(4.dp, EnclaveTokens.cornerRadius)
        assertEquals(2.dp, EnclaveTokens.borderWidth)
        assertEquals(2.dp, EnclaveTokens.hardShadowOffset)
        assertEquals(CornerSize(4.dp), EnclaveTokens.inputBarShape.topStart)
        assertEquals(CornerSize(0.dp), EnclaveTokens.inputBarShape.bottomEnd)
        assertEquals(4.dp, EnclaveTokens.rowSpacing)
        assertEquals(48.dp, EnclaveTokens.trailingActionSize)
        assertEquals(72.dp, EnclaveTokens.albumThumbnailSize)
        assertEquals(44.dp, EnclaveTokens.iconButtonSize)
        assertEquals(0.8.sp, EnclaveTokens.sectionHeaderLetterSpacing)
    }
}
