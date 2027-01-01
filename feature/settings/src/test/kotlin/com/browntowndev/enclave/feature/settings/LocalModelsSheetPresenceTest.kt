package com.browntowndev.enclave.feature.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * ENC-911 review (M3): a registered model whose files are absent keeps its
 * preset access and delete affordance (preset count + swipe via callback),
 * opens its config list on tap, and still offers the download action.
 */
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class LocalModelsSheetPresenceTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    private val absentConfiguredAsset =
        LocalModelAssetUi(
            metadataId = "qwen-absent",
            huggingFaceModelName = "test/qwen.gguf",
            friendlyName = "Qwen Absent",
            providerName = "test",
            format = "GGUF",
            remoteFileName = "qwen.gguf",
            sizeInBytes = 1_000_000L,
            configurations = listOf(LocalModelConfigUi(id = "cfg-1", displayName = "Default")),
            isSoftDeleted = false,
            isFilesPresent = false,
        )

    @Test
    fun absentConfiguredModel_showsPresetCountNotDownloadedLabelAndDownloadAction() {
        composeExtension.setContent {
            EnclaveTheme {
                LocalModelAssetListView(
                    lists =
                        LocalModelAssetLists(
                            modelPacks = emptyList(),
                            localModels = listOf(absentConfiguredAsset),
                            availableToDownloadModels = emptyList(),
                        ),
                    reDownloadProgress =
                        ReDownloadProgressStates(
                            reDownloadStates = emptyMap(),
                            packReDownloadStates = emptyMap(),
                        ),
                    callbacks =
                        LocalModelAssetListCallbacks(
                            onDismiss = {},
                            onSelectAsset = {},
                            onRequestDeleteAsset = {},
                            onReDownloadModel = {},
                            onDownloadModelPack = {},
                            onRequestDeleteModelPack = {},
                        ),
                )
            }
        }

        composeExtension.onNodeWithText("1 Preset(s)").assertIsDisplayed()
        composeExtension.onNodeWithText(ModelPackUiMapper.LABEL_NOT_CHOSEN).assertIsDisplayed()
        composeExtension.onNodeWithContentDescription("Download Model Qwen Absent").assertIsDisplayed()
    }

    @Test
    fun absentConfiguredModel_tapOpensPresets_downloadIconDownloads() {
        val selected = mutableListOf<LocalModelAssetUi>()
        val downloads = mutableListOf<String>()
        composeExtension.setContent {
            EnclaveTheme {
                LocalModelAssetListView(
                    lists =
                        LocalModelAssetLists(
                            modelPacks = emptyList(),
                            localModels = listOf(absentConfiguredAsset),
                            availableToDownloadModels = emptyList(),
                        ),
                    reDownloadProgress =
                        ReDownloadProgressStates(
                            reDownloadStates = emptyMap(),
                            packReDownloadStates = emptyMap(),
                        ),
                    callbacks =
                        LocalModelAssetListCallbacks(
                            onDismiss = {},
                            onSelectAsset = { selected += it },
                            onRequestDeleteAsset = {},
                            onReDownloadModel = { downloads += it },
                            onDownloadModelPack = {},
                            onRequestDeleteModelPack = {},
                        ),
                )
            }
        }

        composeExtension.onNodeWithText("Qwen Absent").performClick()
        assertEquals(listOf(absentConfiguredAsset), selected)
        assertEquals(emptyList<String>(), downloads)

        composeExtension.onNodeWithContentDescription("Download Model Qwen Absent").performClick()
        assertEquals(listOf("qwen-absent"), downloads)
    }

    @Test
    fun absentConfiguredModel_isSwipeableForDelete() {
        // Delete availability is encoded by the non-null callback: the caller
        // passes it for absent-but-configured rows (M3), which enables swipe.
        assertEquals(true, isLocalModelAssetSwipeable({}))
        assertEquals(false, isLocalModelAssetSwipeable(null))
    }
}
