package com.browntowndev.enclave.core.ui.component

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryIconButton
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class EnclaveSecondaryIconButtonTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun whenNeoSecondaryIconButtonIsClicked_thenOnClickFires() {
        var clicked = false

        composeExtension.setContent {
            EnclaveTheme {
                EnclaveSecondaryIconButton(
                    onClick = { clicked = true },
                    icon = Icons.Default.ContentCopy,
                    contentDescription = "Copy",
                )
            }
        }

        composeExtension.onNodeWithContentDescription("Copy").performClick()

        assertTrue(clicked)
    }
}
