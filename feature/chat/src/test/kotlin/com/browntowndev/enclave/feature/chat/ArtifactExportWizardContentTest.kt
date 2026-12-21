package com.browntowndev.enclave.feature.chat

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithText
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.feature.chat.artifactexport.ArtifactExportWizardContent
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension
import org.robolectric.annotation.Config

@ExtendWith(RobolectricExtension::class)
@Config(instrumentedPackages = ["androidx.loader.content"])
@Tag("slow")
class ArtifactExportWizardContentTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun `format step continue disabled until format selected`() {
        composeExtension.setContent {
            EnclaveTheme {
                ArtifactExportWizardContent(
                    state =
                        ArtifactExportSheetState.Visible(
                            messageId = "m",
                            artifactId = "a",
                            title = "My doc",
                            step = ArtifactExportWizardStep.CHOOSE_FORMAT,
                            selectedFormat = null,
                            selectedDestination = null,
                            isExporting = false,
                            documentJson = """{"blocks":[]}""",
                        ),
                    onDismiss = {},
                    onSelectFormat = {},
                    onSelectDestination = {},
                    onBack = {},
                    onNext = {},
                    onConfirmExport = {},
                )
            }
        }
        composeExtension.onNodeWithText("Next").assertIsNotEnabled()
    }

    @Test
    fun `when format preselected next is enabled`() {
        composeExtension.setContent {
            EnclaveTheme {
                ArtifactExportWizardContent(
                    state =
                        ArtifactExportSheetState.Visible(
                            messageId = "m",
                            artifactId = "a",
                            title = "My doc",
                            step = ArtifactExportWizardStep.CHOOSE_FORMAT,
                            selectedFormat = WizardExportFormat.PDF,
                            selectedDestination = null,
                            isExporting = false,
                            documentJson = """{"blocks":[]}""",
                        ),
                    onDismiss = {},
                    onSelectFormat = {},
                    onSelectDestination = {},
                    onBack = {},
                    onNext = {},
                    onConfirmExport = {},
                )
            }
        }
        composeExtension.onNodeWithText("Next").assertExists()
        composeExtension.onNodeWithText("Next").assertIsEnabled()
    }

    @Test
    fun `destination step shows share and download`() {
        composeExtension.setContent {
            EnclaveTheme {
                ArtifactExportWizardContent(
                    state =
                        ArtifactExportSheetState.Visible(
                            messageId = "m",
                            artifactId = "a",
                            title = "My doc",
                            step = ArtifactExportWizardStep.CHOOSE_DESTINATION,
                            selectedFormat = WizardExportFormat.BOTH,
                            selectedDestination = null,
                            isExporting = false,
                            documentJson = """{"blocks":[]}""",
                        ),
                    onDismiss = {},
                    onSelectFormat = {},
                    onSelectDestination = {},
                    onBack = {},
                    onNext = {},
                    onConfirmExport = {},
                )
            }
        }
        composeExtension.onNodeWithText("Share").assertIsDisplayed()
        composeExtension.onNodeWithText("Download").assertIsDisplayed()
    }

    @Test
    fun `error message is displayed in sheet`() {
        composeExtension.setContent {
            EnclaveTheme {
                ArtifactExportWizardContent(
                    state =
                        ArtifactExportSheetState.Visible(
                            messageId = "m",
                            artifactId = "a",
                            title = "My doc",
                            step = ArtifactExportWizardStep.CHOOSE_DESTINATION,
                            selectedFormat = WizardExportFormat.PDF,
                            selectedDestination = WizardExportDestination.DOWNLOAD,
                            isExporting = false,
                            documentJson = """{"blocks":[]}""",
                            errorMessage = "Export failed",
                        ),
                    onDismiss = {},
                    onSelectFormat = {},
                    onSelectDestination = {},
                    onBack = {},
                    onNext = {},
                    onConfirmExport = {},
                )
            }
        }
        composeExtension.onNodeWithText("Export failed").assertIsDisplayed()
    }

    @Test
    fun `exporting state displays progress and disables action`() {
        composeExtension.setContent {
            EnclaveTheme {
                ArtifactExportWizardContent(
                    state =
                        ArtifactExportSheetState.Visible(
                            messageId = "m",
                            artifactId = "a",
                            title = "My doc",
                            step = ArtifactExportWizardStep.CHOOSE_DESTINATION,
                            selectedFormat = WizardExportFormat.WORD,
                            selectedDestination = WizardExportDestination.DOWNLOAD,
                            isExporting = true,
                            documentJson = """{"blocks":[]}""",
                        ),
                    onDismiss = {},
                    onSelectFormat = {},
                    onSelectDestination = {},
                    onBack = {},
                    onNext = {},
                    onConfirmExport = {},
                )
            }
        }
        composeExtension.onNodeWithText("Exporting…").assertIsDisplayed()
        composeExtension.onNodeWithText("Export").assertIsNotEnabled()
    }
}
