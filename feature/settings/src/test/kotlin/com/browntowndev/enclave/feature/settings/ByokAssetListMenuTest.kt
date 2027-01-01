package com.browntowndev.enclave.feature.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class ByokAssetListMenuTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    private val asset: ApiModelAssetUi = MockSettingsData.apiModels[0]

    private fun setAssetListContent(
        onSelectAsset: (ApiModelAssetUi) -> Unit,
        onEditAsset: (ApiModelAssetUi) -> Unit,
        onRequestDeleteAsset: (ApiModelAssetUi) -> Unit,
    ) {
        composeExtension.setContent {
            EnclaveTheme {
                ByokAssetListView(
                    apiModels = listOf(asset),
                    callbacks =
                        ByokAssetListCallbacks(
                            onDismiss = {},
                            onSelectAsset = onSelectAsset,
                            onEditAsset = onEditAsset,
                            onRequestDeleteAsset = onRequestDeleteAsset,
                            onAddAsset = {},
                        ),
                )
            }
        }
    }

    @Test
    fun providerOverflowEdit_requestsEditForAssetWithoutSelectingRow() {
        var selected: ApiModelAssetUi? = null
        var edited: ApiModelAssetUi? = null
        var deleted: ApiModelAssetUi? = null
        setAssetListContent(
            onSelectAsset = { selected = it },
            onEditAsset = { edited = it },
            onRequestDeleteAsset = { deleted = it },
        )

        composeExtension
            .onNodeWithContentDescription("Provider options")
            .assertIsDisplayed()
            .performClick()
        composeExtension.waitForIdle()

        assertNull(selected)

        composeExtension.onNodeWithText("Edit").assertIsDisplayed().performClick()
        composeExtension.waitForIdle()

        assertEquals(asset, edited)
        assertNull(selected)
        assertNull(deleted)
    }

    @Test
    fun providerOverflowDelete_requestsDeleteForAssetWithoutSelectingRow() {
        var selected: ApiModelAssetUi? = null
        var edited: ApiModelAssetUi? = null
        var deleted: ApiModelAssetUi? = null
        setAssetListContent(
            onSelectAsset = { selected = it },
            onEditAsset = { edited = it },
            onRequestDeleteAsset = { deleted = it },
        )

        composeExtension.onNodeWithContentDescription("Provider options").performClick()
        composeExtension.waitForIdle()
        composeExtension.onNodeWithText("Delete").assertIsDisplayed().performClick()
        composeExtension.waitForIdle()

        assertEquals(asset, deleted)
        assertNull(edited)
        assertNull(selected)
    }

    @Test
    fun providerRowTap_stillSelectsAsset() {
        var selected: ApiModelAssetUi? = null
        setAssetListContent(
            onSelectAsset = { selected = it },
            onEditAsset = {},
            onRequestDeleteAsset = {},
        )

        composeExtension.onNodeWithText(asset.displayName).assertIsDisplayed().performClick()
        composeExtension.waitForIdle()

        assertEquals(asset, selected)
    }
}
