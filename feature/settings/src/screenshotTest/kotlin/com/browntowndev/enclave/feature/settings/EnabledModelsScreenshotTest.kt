package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedMediaCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsState
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import java.time.ZoneOffset

private const val GOLDEN_BUILT_AT_MILLIS = 1_798_568_760_000L

private val goldenCloudCatalog =
    listOf(
        ProvidedRosterModel(
            modelId = "anthropic/claude-sonnet-4.5",
            displayName = "Anthropic: Claude Sonnet 4.5",
            isMultimodal = true,
            contextLength = 1_000_000,
            promptUsdPerMillion = 3.0,
            completionUsdPerMillion = 15.0,
            supportsReasoning = true,
        ),
        ProvidedRosterModel(
            modelId = "google/gemini-2.5-flash",
            displayName = "Google: Gemini 2.5 Flash",
            isMultimodal = true,
            contextLength = 1_048_576,
            promptUsdPerMillion = 0.30,
            completionUsdPerMillion = 2.50,
            supportsReasoning = false,
        ),
        ProvidedRosterModel(
            modelId = "openai/gpt-5-mini",
            displayName = "OpenAI: GPT-5 Mini",
            isMultimodal = true,
            contextLength = 400_000,
            promptUsdPerMillion = 0.25,
            completionUsdPerMillion = 2.0,
            supportsReasoning = true,
        ),
        ProvidedRosterModel(
            modelId = "mistralai/mistral-large-3",
            displayName = "Mistral: Mistral Large 3",
            isMultimodal = false,
            contextLength = 256_000,
            promptUsdPerMillion = 2.0,
            completionUsdPerMillion = 6.0,
            supportsReasoning = false,
        ),
    )

private val goldenMediaCatalog =
    listOf(
        DiscoveredApiModel(
            id = "fal-ai/flux-2-pro",
            name = "FLUX.2 Pro",
            category = "text-to-image",
            tasks = setOf(MediaTask.TEXT_TO_IMAGE),
        ),
        DiscoveredApiModel(
            id = "fal-ai/nano-banana-pro",
            name = "Nano Banana Pro",
            category = "image-to-image",
            tasks = setOf(MediaTask.EDIT_IMAGE),
        ),
        DiscoveredApiModel(
            id = "fal-ai/kling-video/v2.5-turbo/pro",
            name = "Kling Video 2.5 Turbo Pro",
            category = "image-to-video",
            tasks = setOf(MediaTask.IMAGE_TO_VIDEO),
        ),
        DiscoveredApiModel(
            id = "fal-ai/veo3",
            name = "Veo 3",
            category = "text-to-video",
            tasks = setOf(MediaTask.TEXT_TO_VIDEO),
        ),
    )

private fun goldenCloudState(
    enabledIds: Set<String> = setOf("anthropic/claude-sonnet-4.5", "google/gemini-2.5-flash"),
    trendingIds: List<String> = listOf("anthropic/claude-sonnet-4.5", "mistralai/mistral-large-3"),
    blockedMessage: EnabledModelsBlockedReason? = null,
    defaultModels: List<DefaultModelAssignment> = emptyList(),
): EnabledModelsUiState =
    buildEnabledModelsUiState(
        accountPresence = AccountPresenceUi.SIGNED_IN,
        enabledState = EnabledModelsState(enabledModelIds = enabledIds, isSeeded = true),
        transient =
            EnabledModelsTransientState(
                sourceTab = EnabledModelsSourceTabUi.ENCLAVE_CLOUD,
                blockedMessage = blockedMessage,
            ),
        defaultModels = defaultModels,
        catalog = goldenCloudCatalog,
        catalogState =
            ProvidedCatalogLoadState.Loaded(
                models = goldenCloudCatalog,
                builtAtMillis = GOLDEN_BUILT_AT_MILLIS,
                trendingModelIds = trendingIds,
            ),
        mediaCatalogState = ProvidedMediaCatalogLoadState.Loaded(goldenMediaCatalog),
    )

private fun goldenMediaState(
    searchStatus: MediaSearchStatusUi = MediaSearchStatusUi.IDLE,
    searchResults: List<DiscoveredApiModel> = emptyList(),
): EnabledModelsUiState =
    buildEnabledModelsUiState(
        accountPresence = AccountPresenceUi.SIGNED_IN,
        enabledState = EnabledModelsState(isSeeded = true),
        transient =
            EnabledModelsTransientState(
                sourceTab = EnabledModelsSourceTabUi.MEDIA,
                mediaSearch =
                    MediaSearchUiState(
                        query = if (searchStatus == MediaSearchStatusUi.LOADED) "flux" else "",
                        status = searchStatus,
                        results = searchResults.map(::toMediaSearchRowUi),
                    ),
            ),
        defaultModels = emptyList(),
        catalog = goldenCloudCatalog,
        catalogState =
            ProvidedCatalogLoadState.Loaded(
                models = goldenCloudCatalog,
                builtAtMillis = GOLDEN_BUILT_AT_MILLIS,
            ),
        mediaState =
            ProvidedMediaEnabledModelsState(
                enabledModelIds = setOf("fal-ai/flux-2-pro", "fal-ai/kling-video/v2.5-turbo/pro"),
                isSeeded = true,
            ),
        mediaCatalogState = ProvidedMediaCatalogLoadState.Loaded(goldenMediaCatalog),
    )

@Composable
private fun StagedEnabledModelsScreen(state: EnabledModelsUiState) {
    CompositionLocalProvider(LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary) {
        EnabledModelsScreen(
            state = state,
            onNavigateBack = {},
            lastFetchedZone = ZoneOffset.UTC,
        )
    }
}

@PreviewTest
@Preview(name = "EnabledModels Cloud Sections Light", showBackground = true)
@Composable
fun EnabledModelsCloudSectionsLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { StagedEnabledModelsScreen(goldenCloudState()) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels Cloud Sections Dark", showBackground = true)
@Composable
fun EnabledModelsCloudSectionsDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { StagedEnabledModelsScreen(goldenCloudState()) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels Cloud Browse Light", showBackground = true)
@Composable
fun EnabledModelsCloudBrowseLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost {
            StagedEnabledModelsScreen(
                goldenCloudState(
                    enabledIds = emptySet(),
                    trendingIds = listOf("mistralai/mistral-large-3"),
                ),
            )
        }
    }
}

@PreviewTest
@Preview(name = "EnabledModels Cloud Browse Dark", showBackground = true)
@Composable
fun EnabledModelsCloudBrowseDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost {
            StagedEnabledModelsScreen(
                goldenCloudState(
                    enabledIds = emptySet(),
                    trendingIds = listOf("mistralai/mistral-large-3"),
                ),
            )
        }
    }
}

// ENC-1459: a toggle-blocked reason renders above the scrolling list
// (under the source tabs), so it stays visible wherever the user tapped.
@PreviewTest
@Preview(name = "EnabledModels Toggle Blocked Light", showBackground = true)
@Composable
fun EnabledModelsToggleBlockedLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost {
            StagedEnabledModelsScreen(
                goldenCloudState(
                    blockedMessage =
                        EnabledModelsBlockedReason.ToggleBlocked(
                            "Reassign this model from Default first, then disable it.",
                        ),
                ),
            )
        }
    }
}

@PreviewTest
@Preview(name = "EnabledModels Toggle Blocked Dark", showBackground = true)
@Composable
fun EnabledModelsToggleBlockedDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost {
            StagedEnabledModelsScreen(
                goldenCloudState(
                    blockedMessage =
                        EnabledModelsBlockedReason.ToggleBlocked(
                            "Reassign this model from Default first, then disable it.",
                        ),
                ),
            )
        }
    }
}

// ENC-1461: an assigned + enabled model renders its switch disabled.
private val goldenAssignedModels =
    listOf(
        DefaultModelAssignment(
            modelType = ModelType.DEFAULT,
            source = ModelSource.PROVIDED,
            providedModelId = "anthropic/claude-sonnet-4.5",
        ),
    )

@PreviewTest
@Preview(name = "EnabledModels Assigned Toggle Disabled Light", showBackground = true)
@Composable
fun EnabledModelsAssignedToggleDisabledLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { StagedEnabledModelsScreen(goldenCloudState(defaultModels = goldenAssignedModels)) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels Assigned Toggle Disabled Dark", showBackground = true)
@Composable
fun EnabledModelsAssignedToggleDisabledDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { StagedEnabledModelsScreen(goldenCloudState(defaultModels = goldenAssignedModels)) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels Media Sections Light", showBackground = true)
@Composable
fun EnabledModelsMediaSectionsLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { StagedEnabledModelsScreen(goldenMediaState()) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels Media Sections Dark", showBackground = true)
@Composable
fun EnabledModelsMediaSectionsDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { StagedEnabledModelsScreen(goldenMediaState()) }
    }
}

@PreviewTest
@Preview(name = "EnabledModels Media Search Light", showBackground = true)
@Composable
fun EnabledModelsMediaSearchLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost {
            StagedEnabledModelsScreen(
                goldenMediaState(
                    searchStatus = MediaSearchStatusUi.LOADED,
                    searchResults = listOf(goldenMediaCatalog.first()),
                ).let { base ->
                    base.copy(
                        media =
                            base.media.copy(
                                rows =
                                    base.media.rows.copy(
                                        enabledModels = emptyList(),
                                        trendingModels = emptyList(),
                                        enabledCount = 0,
                                    ),
                            ),
                    )
                },
            )
        }
    }
}

@PreviewTest
@Preview(name = "EnabledModels Media Search Dark", showBackground = true)
@Composable
fun EnabledModelsMediaSearchDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost {
            StagedEnabledModelsScreen(
                goldenMediaState(
                    searchStatus = MediaSearchStatusUi.LOADED,
                    searchResults = listOf(goldenMediaCatalog.first()),
                ).let { base ->
                    base.copy(
                        media =
                            base.media.copy(
                                rows =
                                    base.media.rows.copy(
                                        enabledModels = emptyList(),
                                        trendingModels = emptyList(),
                                        enabledCount = 0,
                                    ),
                            ),
                    )
                },
            )
        }
    }
}

@PreviewTest
@Preview(name = "EnabledModels SortSheet Cloud Light", showBackground = true)
@Composable
fun EnabledModelsSortSheetCloudLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveStagedSheet {
            EnabledModelsSortContent(
                sortOption = EnabledModelsSortOptionUi.NAME_ASCENDING,
                sourceTab = EnabledModelsSourceTabUi.ENCLAVE_CLOUD,
                onOptionSelected = {},
                onDismiss = {},
            )
        }
    }
}

@PreviewTest
@Preview(name = "EnabledModels SortSheet Cloud Dark", showBackground = true)
@Composable
fun EnabledModelsSortSheetCloudDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveStagedSheet {
            EnabledModelsSortContent(
                sortOption = EnabledModelsSortOptionUi.NAME_ASCENDING,
                sourceTab = EnabledModelsSourceTabUi.ENCLAVE_CLOUD,
                onOptionSelected = {},
                onDismiss = {},
            )
        }
    }
}

@PreviewTest
@Preview(name = "EnabledModels SortSheet Media Light", showBackground = true)
@Composable
fun EnabledModelsSortSheetMediaLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveStagedSheet {
            EnabledModelsSortContent(
                sortOption = EnabledModelsSortOptionUi.CATEGORY_ASCENDING,
                sourceTab = EnabledModelsSourceTabUi.MEDIA,
                onOptionSelected = {},
                onDismiss = {},
            )
        }
    }
}

@PreviewTest
@Preview(name = "EnabledModels SortSheet Media Dark", showBackground = true)
@Composable
fun EnabledModelsSortSheetMediaDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveStagedSheet {
            EnabledModelsSortContent(
                sortOption = EnabledModelsSortOptionUi.CATEGORY_ASCENDING,
                sourceTab = EnabledModelsSourceTabUi.MEDIA,
                onOptionSelected = {},
                onDismiss = {},
            )
        }
    }
}
