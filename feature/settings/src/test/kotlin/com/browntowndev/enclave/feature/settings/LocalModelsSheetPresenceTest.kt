package com.browntowndev.enclave.feature.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.jupiter.api.Tag
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * ENC-911 review (M3): a registered model whose files are absent keeps its
 * preset access and delete affordance (preset count + swipe via callback),
 * opens its config list on tap, and still offers the download action.
 */
@RunWith(RobolectricTestRunner::class)
@Tag("slow")
class LocalModelsSheetPresenceTest {
    @get:Rule
    val composeTestRule = createComposeRule()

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
        composeTestRule.setContent {
            EnclaveTheme {
                LocalModelAssetListView(
                    modelPacks = emptyList(),
                    localModels = listOf(absentConfiguredAsset),
                    availableToDownloadModels = emptyList(),
                    reDownloadStates = emptyMap(),
                    packReDownloadStates = emptyMap(),
                    onDismiss = {},
                    onSelectAsset = {},
                    onRequestDeleteAsset = {},
                    onReDownloadModel = {},
                    onDownloadModelPack = {},
                    onRequestDeleteModelPack = {},
                )
            }
        }

        composeTestRule.onNodeWithText("1 Preset(s)").assertIsDisplayed()
        composeTestRule.onNodeWithText(ModelPackUiMapper.LABEL_NOT_CHOSEN).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Download Model Qwen Absent").assertIsDisplayed()
    }

    @Test
    fun absentConfiguredModel_tapOpensPresets_downloadIconDownloads() {
        val selected = mutableListOf<LocalModelAssetUi>()
        val downloads = mutableListOf<String>()
        composeTestRule.setContent {
            EnclaveTheme {
                LocalModelAssetListView(
                    modelPacks = emptyList(),
                    localModels = listOf(absentConfiguredAsset),
                    availableToDownloadModels = emptyList(),
                    reDownloadStates = emptyMap(),
                    packReDownloadStates = emptyMap(),
                    onDismiss = {},
                    onSelectAsset = { selected += it },
                    onRequestDeleteAsset = {},
                    onReDownloadModel = { downloads += it },
                    onDownloadModelPack = {},
                    onRequestDeleteModelPack = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Qwen Absent").performClick()
        assertEquals(listOf(absentConfiguredAsset), selected)
        assertEquals(emptyList<String>(), downloads)

        composeTestRule.onNodeWithContentDescription("Download Model Qwen Absent").performClick()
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
