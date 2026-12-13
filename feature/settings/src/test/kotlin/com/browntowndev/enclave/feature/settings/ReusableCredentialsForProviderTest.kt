package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.byok.reusableCredentialsForProvider
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReusableCredentialsForProviderTest {
    @Test
    fun `includes saved media provider keys for the same API vendor`() {
        val credentials =
            reusableCredentialsForProvider(
                provider = ApiProvider.FAL.toAssignmentUi(),
                apiAssets = emptyList(),
                mediaAssets =
                    listOf(
                        MediaProviderAssetUi(
                            id = "media-image",
                            displayName = "fal.ai Images",
                            provider = ApiProvider.FAL.toAssignmentUi(),
                            capability = MediaCapability.IMAGE.toAssignmentUi(),
                            credentialAlias = "media-image-key",
                        ),
                    ),
            )

        assertEquals(1, credentials.size)
        assertEquals("fal.ai Images", credentials.first().displayName)
        assertEquals("media-image-key", credentials.first().credentialAlias)
        assertTrue(credentials.first().providerLabel.contains("Image"))
    }

    @Test
    fun `dedupes BYOK and media entries that share a credential alias`() {
        val credentials =
            reusableCredentialsForProvider(
                provider = ApiProvider.FAL.toAssignmentUi(),
                apiAssets =
                    listOf(
                        ApiModelAssetUi(
                            credentialsId = "byok-1",
                            displayName = "fal.ai BYOK",
                            provider = ApiProvider.FAL.toAssignmentUi(),
                            baseUrl = null,
                            credentialAlias = "fal-shared",
                            configurations = emptyList(),
                        ),
                    ),
                mediaAssets =
                    listOf(
                        MediaProviderAssetUi(
                            id = "media-image",
                            displayName = "fal.ai Images",
                            provider = ApiProvider.FAL.toAssignmentUi(),
                            capability = MediaCapability.IMAGE.toAssignmentUi(),
                            credentialAlias = "fal-shared",
                        ),
                    ),
            )

        assertEquals(1, credentials.size)
        assertEquals("fal-shared", credentials.first().credentialAlias)
    }

    @Test
    fun `excludes the media provider currently being edited`() {
        val editingId = MediaProviderId("media-video-draft")
        val credentials =
            reusableCredentialsForProvider(
                provider = ApiProvider.FAL.toAssignmentUi(),
                apiAssets = emptyList(),
                mediaAssets =
                    listOf(
                        MediaProviderAssetUi(
                            id = "media-image",
                            displayName = "fal.ai Images",
                            provider = ApiProvider.FAL.toAssignmentUi(),
                            capability = MediaCapability.IMAGE.toAssignmentUi(),
                            credentialAlias = "media-image-key",
                        ),
                        MediaProviderAssetUi(
                            id = editingId.value,
                            displayName = "fal.ai Video",
                            provider = ApiProvider.FAL.toAssignmentUi(),
                            capability = MediaCapability.VIDEO.toAssignmentUi(),
                            credentialAlias = "media-video-key",
                        ),
                    ),
                excludeMediaProviderId = editingId.value,
            )

        assertEquals(1, credentials.size)
        assertEquals("media-image-key", credentials.first().credentialAlias)
    }
}
