package com.browntowndev.enclave.feature.settings

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.byok.DeepSeekBaseUrlField
import com.browntowndev.enclave.core.ui.component.byok.ProviderSelectionField
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DeepSeekEndpoint
import kotlin.test.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class DeepSeekCredentialsFieldsTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun `SCN-UI-002 DeepSeek base URL field is read-only official endpoint`() {
        composeExtension.setContent {
            EnclaveTheme {
                DeepSeekBaseUrlField()
            }
        }

        composeExtension.onNodeWithText("Base URL", useUnmergedTree = true).assertIsDisplayed()
        val fieldNode = composeExtension.onNodeWithText(DeepSeekEndpoint.OFFICIAL.baseUrl, useUnmergedTree = true)
        fieldNode.assertIsDisplayed()
        assertEquals(false, fieldNode.fetchSemanticsNode().config.contains(SemanticsActions.SetText))
    }

    // SCN-UI-003 (mapper-level migration) lives in ApiModelAssetUiMapperTest in
    // :core:presentation:ui since ENC-788 moved migration into the mapper.

    @Test
    fun `SCN-UI-004 selecting DeepSeek provider sets official base URL`() {
        val initialAsset =
            ApiModelAssetUi(
                credentialsId = "cred-1",
                displayName = "OpenAI",
                provider = ApiProvider.OPENAI.toAssignmentUi(),
                baseUrl = "https://api.openai.com/v1",
                credentialAlias = "alias",
                configurations = emptyList(),
            )
        var updatedAsset: ApiModelAssetUi? = null
        composeExtension.setContent {
            EnclaveTheme {
                ProviderSelectionField(
                    asset = initialAsset,
                    onAssetChange = { updatedAsset = it },
                )
            }
        }

        composeExtension.onNodeWithText("OpenAI", useUnmergedTree = true).performClick()
        composeExtension.onNodeWithText("DeepSeek", useUnmergedTree = true).performClick()
        composeExtension.waitForIdle()

        assertEquals(ApiProvider.DEEPSEEK.toAssignmentUi(), updatedAsset?.provider)
        assertEquals(DeepSeekEndpoint.OFFICIAL.baseUrl, updatedAsset?.baseUrl)
    }
}
