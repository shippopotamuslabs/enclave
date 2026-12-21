package com.browntowndev.enclave.feature.studio

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.domain.model.media.ImageGenerationSettings
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelPolicy
import com.browntowndev.enclave.feature.studio.components.StudioOptionsSheetContent
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class StudioImageSettingsUiTest {
  @RegisterExtension
  val composeExtension = ComposeRuleExtension()

  @Test
  fun `STU-004 Studio bottom sheet shows Resolution for SDXL as 1024x1024`() {
    val capabilities =
      LocalImageGenerationModelPolicy.providerCapabilitiesFor(LocalImageGenerationModelId.SDXL_QNN)

    composeExtension.setContent {
      EnclaveTheme {
        StudioOptionsSheetContent(
          state =
            StudioUiState(
              settings =
                ImageGenerationSettings(
                  imageResolution = "1024x1024",
                  diffusionSteps = 8,
                ).toUi(),
              capabilities = capabilities.toUi(),
            ),
          onDismiss = {},
          onUpdateSettings = {},
          onContinualModeChange = {},
          onMediaTypeChange = {},
          onTemplateSelected = {},
        )
      }
    }

    composeExtension.onNodeWithText("Resolution").performScrollTo().assertIsDisplayed()
    composeExtension.onNodeWithText("1024x1024").performScrollTo().assertIsDisplayed()
    composeExtension.onNodeWithText("Quality").assertDoesNotExist()
  }

  @Test
  fun `STU-005 Studio bottom sheet shows Diffusion Steps for SDXL`() {
    val capabilities =
      LocalImageGenerationModelPolicy.providerCapabilitiesFor(LocalImageGenerationModelId.SDXL_QNN)

    composeExtension.setContent {
      EnclaveTheme {
        StudioOptionsSheetContent(
          state =
            StudioUiState(
              settings =
                ImageGenerationSettings(
                  imageResolution = "1024x1024",
                  diffusionSteps = 8,
                ).toUi(),
              capabilities = capabilities.toUi(),
            ),
          onDismiss = {},
          onUpdateSettings = {},
          onContinualModeChange = {},
          onMediaTypeChange = {},
          onTemplateSelected = {},
        )
      }
    }

    composeExtension.onNodeWithText("Diffusion Steps").performScrollTo().assertIsDisplayed()
    composeExtension.onNodeWithText("8").performScrollTo().assertIsDisplayed()
    composeExtension.onNodeWithText("12").performScrollTo().assertIsDisplayed()
    composeExtension.onNodeWithText("16").performScrollTo().assertIsDisplayed()
    composeExtension.onNodeWithText("20").performScrollTo().assertIsDisplayed()
    composeExtension.onNodeWithText("24").performScrollTo().assertIsDisplayed()
    composeExtension.onNodeWithText("30").performScrollTo().assertIsDisplayed()
  }

  @Test
  fun `STU-006 Studio bottom sheet hides Diffusion Steps for SD15`() {
    val capabilities =
      LocalImageGenerationModelPolicy.providerCapabilitiesFor(LocalImageGenerationModelId.SD15_QNN)

    composeExtension.setContent {
      EnclaveTheme {
        StudioOptionsSheetContent(
          state =
            StudioUiState(
              settings =
                ImageGenerationSettings(
                  imageResolution = "512x512",
                ).toUi(),
              capabilities = capabilities.toUi(),
            ),
          onDismiss = {},
          onUpdateSettings = {},
          onContinualModeChange = {},
          onMediaTypeChange = {},
          onTemplateSelected = {},
        )
      }
    }

    composeExtension.onNodeWithText("Resolution").performScrollTo().assertIsDisplayed()
    composeExtension.onNodeWithText("512x512").performScrollTo().assertIsDisplayed()
    composeExtension.onNodeWithText("Quality").assertDoesNotExist()
    composeExtension.onNodeWithText("Diffusion Steps").assertDoesNotExist()
  }

  @Test
  fun `STU-007 Studio bottom sheet shows Edit Strength when reference image attached`() {
    val capabilities =
      LocalImageGenerationModelPolicy.providerCapabilitiesFor(LocalImageGenerationModelId.SDXL_QNN)

    composeExtension.setContent {
      EnclaveTheme {
        StudioOptionsSheetContent(
          state =
            StudioUiState(
              settings =
                ImageGenerationSettings(
                  imageResolution = "1024x1024",
                  diffusionSteps = 8,
                  referenceImageUri = "content://reference",
                  img2ImgDenoiseStrength = 0.4f,
                ).toUi(),
              capabilities = capabilities.toUi(),
            ),
          onDismiss = {},
          onUpdateSettings = {},
          onContinualModeChange = {},
          onMediaTypeChange = {},
          onTemplateSelected = {},
        )
      }
    }

    composeExtension.onNodeWithText("Edit Strength").performScrollTo().assertIsDisplayed()
    composeExtension.onNodeWithText("40%").performScrollTo().assertIsDisplayed()
  }

  @Test
  fun `STU-008 Studio bottom sheet hides Edit Strength without reference image`() {
    val capabilities =
      LocalImageGenerationModelPolicy.providerCapabilitiesFor(LocalImageGenerationModelId.SDXL_QNN)

    composeExtension.setContent {
      EnclaveTheme {
        StudioOptionsSheetContent(
          state =
            StudioUiState(
              settings =
                ImageGenerationSettings(
                  imageResolution = "1024x1024",
                  diffusionSteps = 8,
                ).toUi(),
              capabilities = capabilities.toUi(),
            ),
          onDismiss = {},
          onUpdateSettings = {},
          onContinualModeChange = {},
          onMediaTypeChange = {},
          onTemplateSelected = {},
        )
      }
    }

    composeExtension.onNodeWithText("Edit Strength").assertDoesNotExist()
  }
}
