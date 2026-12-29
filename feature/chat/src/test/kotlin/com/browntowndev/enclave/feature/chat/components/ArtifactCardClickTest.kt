package com.browntowndev.enclave.feature.chat.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.chat.ArtifactCardUiModel
import com.browntowndev.enclave.feature.chat.components.assistantresponse.ArtifactCard
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/** Whole-card tap fires the card click (ENC-1277). */
@ExtendWith(RobolectricExtension::class)
@Config(instrumentedPackages = ["androidx.loader.content"])
@Tag("slow")
class ArtifactCardClickTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun `clicking the card body fires onClick once`() {
        var clicks = 0
        composeExtension.setContent {
            EnclaveTheme {
                ArtifactCard(
                    card =
                        ArtifactCardUiModel(
                            artifactId = "a1",
                            title = "Quarterly Plan",
                            documentJson = "{}",
                            badgeLabel = "PDF",
                            metaLine = "PDF \u00B7 212 KB \u00B7 Edited 2h ago",
                            libraryItemId = "a1",
                            mimeType = "application/pdf",
                        ),
                    onClick = { clicks++ },
                )
            }
        }

        composeExtension.onNode(hasClickAction()).assertIsDisplayed().performClick()
        composeExtension.onNodeWithText("Quarterly Plan").assertIsDisplayed()

        assertEquals(1, clicks)
    }
}
