package com.browntowndev.enclave.feature.studio.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveNavRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveStepper
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.shimmerEffect
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.studio.ModelPickerPane
import com.browntowndev.enclave.feature.studio.R
import com.browntowndev.enclave.feature.studio.StudioAspectRatioUi
import com.browntowndev.enclave.feature.studio.StudioCapabilitiesUi
import com.browntowndev.enclave.feature.studio.StudioCapablePresetsUi
import com.browntowndev.enclave.feature.studio.StudioGenerationSettingsUi
import com.browntowndev.enclave.feature.studio.StudioImageSettingsUi
import com.browntowndev.enclave.feature.studio.StudioMediaTypeUi
import com.browntowndev.enclave.feature.studio.StudioModelOptionUi
import com.browntowndev.enclave.feature.studio.StudioOverrideKind
import com.browntowndev.enclave.feature.studio.StudioQualityUi
import com.browntowndev.enclave.feature.studio.StudioSheetView
import com.browntowndev.enclave.feature.studio.StudioTemplateUi
import com.browntowndev.enclave.feature.studio.StudioUiState
import com.browntowndev.enclave.feature.studio.StudioVideoSettingsUi
import kotlin.math.roundToInt

@Composable
fun StudioTemplateRow(
    templates: List<StudioTemplateUi>,
    selectedTemplateId: String?,
    onTemplateSelected: (StudioTemplateUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(horizontal = 4.dp),
    ) {
        items(templates, key = { template -> template.id }) { template ->
            TemplateChip(
                template = template,
                isSelected = template.id == selectedTemplateId,
                onClick = { onTemplateSelected(template) },
            )
        }
    }
}

@Composable
fun TemplateChip(
    template: StudioTemplateUi,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val imageModel =
        remember(template.exampleUri) {
            when (template.exampleUri) {
                "cyberpunk" -> R.drawable.cyberpunk
                "oil_painting" -> R.drawable.oil_painting
                "anime" -> R.drawable.anime
                "cinematic" -> R.drawable.cinematic
                else -> template.exampleUri.takeIf { it.isNotEmpty() }
            }
        }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            modifier
                .width(80.dp)
                .clickable(onClick = onClick),
    ) {
        Box(
            modifier =
                Modifier
                    .size(64.dp)
                    .clip(EnclaveThemeAccessor.shapes.panel)
                    .border(
                        width = EnclaveThemeAccessor.spec.surfacePolicy.outlinedBorderWidth,
                        color = if (isSelected) EnclaveThemeAccessor.colors.accent else enclaveBorderColor(),
                        shape = EnclaveThemeAccessor.shapes.panel,
                    ),
        ) {
            AsyncImage(
                model = imageModel,
                contentDescription = template.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            if (isSelected) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .background(EnclaveThemeAccessor.colors.accent.copy(alpha = 0.2f)),
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = template.name,
            style = EnclaveThemeAccessor.spec.typography.labelSmall,
            color = if (isSelected) EnclaveThemeAccessor.colors.accent else EnclaveThemeAccessor.colors.textPrimary,
            maxLines = 1,
        )
    }
}

@Composable
fun SettingRow(
    label: String,
    subLabel: String = "",
    stacked: Boolean = false,
    controlFullWidth: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val useStacked = stacked || controlFullWidth
    val layoutModifier =
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)

    if (useStacked) {
        Column(
            modifier = layoutModifier,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column {
                Text(text = label, style = EnclaveThemeAccessor.spec.typography.titleMedium)
                if (subLabel.isNotEmpty()) {
                    Text(
                        text = subLabel,
                        style = EnclaveThemeAccessor.spec.typography.bodySmall,
                        color = EnclaveThemeAccessor.colors.textMuted,
                    )
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                content()
            }
        }
    } else {
        Row(
            modifier = layoutModifier,
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f, fill = false)) {
                Text(text = label, style = EnclaveThemeAccessor.spec.typography.titleMedium)
                if (subLabel.isNotEmpty()) {
                    Text(
                        text = subLabel,
                        style = EnclaveThemeAccessor.spec.typography.bodySmall,
                        color = EnclaveThemeAccessor.colors.textMuted,
                    )
                }
            }
            Spacer(modifier = Modifier.width(16.dp))
            Box(contentAlignment = Alignment.CenterEnd) {
                content()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioOptionsBottomSheet(
    state: StudioUiState,
    onDismiss: () -> Unit,
    onUpdateSettings: (StudioGenerationSettingsUi) -> Unit,
    onContinualModeChange: (Boolean) -> Unit,
    onMediaTypeChange: (StudioMediaTypeUi) -> Unit,
    onTemplateSelected: (StudioTemplateUi) -> Unit,
    onOpenModelPicker: () -> Unit = {},
    onStageModelSelection: (StudioModelOptionUi) -> Unit = {},
    onConfirmModelSelection: () -> Unit = {},
    onCancelModelPicker: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    EnclaveModalBottomSheet(
        modifier = modifier,
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        StudioOptionsSheetContent(
            state = state,
            onDismiss = onDismiss,
            onUpdateSettings = onUpdateSettings,
            onContinualModeChange = onContinualModeChange,
            onMediaTypeChange = onMediaTypeChange,
            onTemplateSelected = onTemplateSelected,
            onOpenModelPicker = onOpenModelPicker,
            onStageModelSelection = onStageModelSelection,
            onConfirmModelSelection = onConfirmModelSelection,
            onCancelModelPicker = onCancelModelPicker,
        )
    }
}

@Composable
fun PillSelector(
    selected: String,
    options: List<String>,
    onSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedIndex = options.indexOf(selected).coerceAtLeast(0)
    EnclaveSegmentedControl(
        options = options,
        selectedIndex = selectedIndex,
        onOptionSelected = { index -> onSelected(options[index]) },
        modifier = modifier,
    )
}

private const val MAX_DURATION_PILL_OPTIONS = 6

@Composable
private fun StudioShimmerColors(): Pair<Color, Color> =
    EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.05f) to
        EnclaveThemeAccessor.colors.textPrimary.copy(alpha = 0.15f)

@Composable
private fun StudioSettingsShimmerBar(
    progressState: State<Float>,
    baseColor: Color,
    highlightColor: Color,
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = 40.dp,
) {
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(height)
                .clip(RoundedCornerShape(EnclaveThemeAccessor.shapes.smallCorner))
                .shimmerEffect(
                    progressState = progressState,
                    baseColor = baseColor,
                    highlightColor = highlightColor,
                ),
    )
}

@Composable
internal fun StudioSettingsShimmerBlock(
    rowCount: Int,
    modifier: Modifier = Modifier,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "studioSettingsShimmer")
    val progressState =
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(durationMillis = 1500, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
            label = "studioSettingsShimmerProgress",
        )
    val (baseColor, highlightColor) = StudioShimmerColors()
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        repeat(rowCount) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StudioSettingsShimmerBar(
                    progressState = progressState,
                    baseColor = baseColor,
                    highlightColor = highlightColor,
                    height = 16.dp,
                    modifier = Modifier.fillMaxWidth(0.35f),
                )
                StudioSettingsShimmerBar(
                    progressState = progressState,
                    baseColor = baseColor,
                    highlightColor = highlightColor,
                )
            }
        }
    }
}

@Composable
internal fun StudioAspectRatioShimmer(modifier: Modifier = Modifier) {
    val infiniteTransition = rememberInfiniteTransition(label = "studioAspectShimmer")
    val progressState =
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(durationMillis = 1500, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
            label = "studioAspectShimmerProgress",
        )
    val (baseColor, highlightColor) = StudioShimmerColors()
    LazyRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(5, key = { index -> "template-skeleton-$index" }) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(width = 48.dp, height = 64.dp)
                            .clip(RoundedCornerShape(EnclaveThemeAccessor.shapes.extraSmallCorner))
                            .shimmerEffect(
                                progressState = progressState,
                                baseColor = baseColor,
                                highlightColor = highlightColor,
                            ),
                )
                Box(
                    modifier =
                        Modifier
                            .width(32.dp)
                            .height(12.dp)
                            .clip(RoundedCornerShape(EnclaveThemeAccessor.shapes.extraSmallCorner))
                            .shimmerEffect(
                                progressState = progressState,
                                baseColor = baseColor,
                                highlightColor = highlightColor,
                            ),
                )
            }
        }
    }
}

@Composable
internal fun VideoDurationControl(
    settings: StudioVideoSettingsUi,
    durationOptions: List<String>,
    onUpdateSettings: (StudioVideoSettingsUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (durationOptions.size > MAX_DURATION_PILL_OPTIONS) {
        val selectedLabel =
            settings.apiDuration
                ?: durationOptions.firstOrNull { token ->
                    token.removeSuffix("s").toIntOrNull() == settings.videoDuration
                }
                ?: "${settings.videoDuration}s"
        val selectedIndex = durationOptions.indexOf(selectedLabel).coerceAtLeast(0)
        val sliderSteps = (durationOptions.size - 2).coerceAtLeast(0)
        Column(modifier = modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = selectedLabel,
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = "${selectedIndex + 1} / ${durationOptions.size}",
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Slider(
                value = selectedIndex.toFloat(),
                onValueChange = { raw ->
                    val index = raw.roundToInt().coerceIn(0, durationOptions.lastIndex)
                    val durationStr = durationOptions[index]
                    val seconds = durationStr.removeSuffix("s").toIntOrNull() ?: settings.videoDuration
                    onUpdateSettings(
                        settings.copy(
                            videoDuration = seconds,
                            apiDuration = durationStr,
                        ),
                    )
                },
                valueRange = 0f..durationOptions.lastIndex.toFloat(),
                steps = sliderSteps,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    } else {
        PillSelector(
            selected =
                settings.apiDuration
                    ?: durationOptions.firstOrNull { token ->
                        token.removeSuffix("s").toIntOrNull() == settings.videoDuration
                    }
                    ?: "${settings.videoDuration}s",
            options = durationOptions,
            onSelected = { durationStr ->
                val seconds = durationStr.removeSuffix("s").toIntOrNull() ?: settings.videoDuration
                onUpdateSettings(
                    settings.copy(
                        videoDuration = seconds,
                        apiDuration = durationStr,
                    ),
                )
            },
            modifier = modifier,
        )
    }
}

@Composable
fun StudioOptionsSheetContent(
    state: StudioUiState,
    onDismiss: () -> Unit,
    onUpdateSettings: (StudioGenerationSettingsUi) -> Unit,
    onContinualModeChange: (Boolean) -> Unit,
    onMediaTypeChange: (StudioMediaTypeUi) -> Unit,
    onTemplateSelected: (StudioTemplateUi) -> Unit,
    onOpenModelPicker: () -> Unit = {},
    onStageModelSelection: (StudioModelOptionUi) -> Unit = {},
    onConfirmModelSelection: () -> Unit = {},
    onCancelModelPicker: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val sheetView = if (state.isModelPickerVisible) StudioSheetView.ModelPicker else StudioSheetView.Settings
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        horizontalAlignment = Alignment.Start,
    ) {
        EnclaveSheetHeader(
            title = "Studio Settings",
            onDismiss = onDismiss,
        )

        EnclaveNavRow(
            title = state.activeModelDisplayName ?: "Default",
            subtitle = state.resolvedModelTypeLabel,
            onClick = onOpenModelPicker,
            modifier = Modifier.padding(horizontal = 8.dp),
        )

        Spacer(modifier = Modifier.height(8.dp))

        AnimatedContent(
            targetState = sheetView,
            transitionSpec = {
                if (targetState == StudioSheetView.ModelPicker) {
                    // Settings out to the left, picker in from the right.
                    (slideInHorizontally { it } togetherWith slideOutHorizontally { -it })
                } else {
                    // Picker out to the right, settings in from the left.
                    (slideInHorizontally { -it } togetherWith slideOutHorizontally { it })
                } using SizeTransform(clip = false)
            },
            contentKey = { it },
            label = "studioSheetView",
        ) { view ->
            when (view) {
                StudioSheetView.Settings ->
                    SettingsPane(
                        state = state,
                        onUpdateSettings = onUpdateSettings,
                        onContinualModeChange = onContinualModeChange,
                        onMediaTypeChange = onMediaTypeChange,
                        onTemplateSelected = onTemplateSelected,
                    )
                StudioSheetView.ModelPicker ->
                    ModelPickerPane(
                        assets = state.modelPickerAssets,
                        selectedId = state.selectedModelIdInPicker,
                        modelTypeLabel = state.resolvedModelTypeLabel,
                        onStageSelection = onStageModelSelection,
                        onConfirm = onConfirmModelSelection,
                        onCancel = onCancelModelPicker,
                    )
            }
        }

        Spacer(modifier = Modifier.height(32.dp))
    }
}

@Composable
fun AspectRatioSelector(
    selected: StudioAspectRatioUi,
    options: List<StudioAspectRatioUi>,
    onSelected: (StudioAspectRatioUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(options, key = { ratio -> ratio }) { ratio ->
            val isSelected = selected == ratio
            val ratioValue =
                when (ratio) {
                    StudioAspectRatioUi.ONE_ONE -> 1f
                    StudioAspectRatioUi.THREE_FOUR -> 3f / 4f
                    StudioAspectRatioUi.FOUR_THREE -> 4f / 3f
                    StudioAspectRatioUi.NINE_SIXTEEN -> 9f / 16f
                    StudioAspectRatioUi.SIXTEEN_NINE -> 16f / 9f
                    StudioAspectRatioUi.TWO_THREE -> 2f / 3f
                    StudioAspectRatioUi.THREE_TWO -> 3f / 2f
                    StudioAspectRatioUi.TWENTY_ONE_NINE -> 21f / 9f
                    StudioAspectRatioUi.FIVE_FOUR -> 5f / 4f
                }

            Column(
                modifier =
                    Modifier
                        .clickable { onSelected(ratio) }
                        .width(IntrinsicSize.Min),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .height(48.dp)
                            .width(48.dp * ratioValue.coerceAtLeast(0.5f).coerceAtMost(2f))
                            .clip(EnclaveThemeAccessor.shapes.panel)
                            .background(
                                color =
                                    if (isSelected) {
                                        EnclaveThemeAccessor.colors.textPrimary
                                    } else {
                                        EnclaveThemeAccessor.colors.textMuted.copy(alpha = 0.3f)
                                    },
                            ).border(
                                width = if (isSelected) 2.dp else 0.dp,
                                color = if (isSelected) EnclaveThemeAccessor.colors.accent else Color.Transparent,
                                shape = EnclaveThemeAccessor.shapes.thumbnailCorner,
                            ),
                )
                Text(
                    text = ratio.ratio,
                    style = EnclaveThemeAccessor.spec.typography.labelSmall,
                    color =
                        if (isSelected) {
                            EnclaveThemeAccessor.colors.textPrimary
                        } else {
                            EnclaveThemeAccessor.colors.textMuted
                        },
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
internal fun GenerationCountPicker(
    count: Int,
    onCountChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveStepper(
        value = count,
        onValueChange = onCountChange,
        modifier = modifier,
        min = StudioImageSettingsUi.MIN_GENERATION_COUNT,
        max = StudioImageSettingsUi.MAX_GENERATION_COUNT,
    )
}

private val previewImageTemplates =
    listOf(
        StudioTemplateUi("1", "Cyberpunk", "cyberpunk", "Neon lighting, ", " 8k"),
        StudioTemplateUi("2", "Oil Painting", "oil_painting", "Oil painting of ", " canvas"),
        StudioTemplateUi("3", "Anime", "anime", "Anime style ", " vibrant"),
        StudioTemplateUi("4", "Cinematic", "cinematic", "Cinematic shot ", " dramatic"),
    )

private val previewStudioCapabilities =
    StudioCapabilitiesUi(
        supportedAspectRatios =
            listOf(
                StudioAspectRatioUi.ONE_ONE,
                StudioAspectRatioUi.THREE_FOUR,
                StudioAspectRatioUi.FOUR_THREE,
                StudioAspectRatioUi.NINE_SIXTEEN,
                StudioAspectRatioUi.SIXTEEN_NINE,
                StudioAspectRatioUi.TWO_THREE,
                StudioAspectRatioUi.THREE_TWO,
            ),
        supportedImageQualities = listOf(StudioQualityUi.SPEED, StudioQualityUi.QUALITY),
        supportedVideoQualities = listOf(StudioQualityUi.SPEED, StudioQualityUi.QUALITY),
        supportedVideoResolutions = listOf("720p", "1080p"),
        supportedVideoDurations = listOf(5, 10),
        supportsVideo = true,
    )

private val previewPickerAssets =
    StudioCapablePresetsUi(
        mediaAssets =
            listOf(
                StudioModelOptionUi("fal-1", "Fal Aura", "Image", StudioOverrideKind.MEDIA_PROVIDER, "Fal Aura"),
                StudioModelOptionUi("fal-2", "Fal Flux", "Image", StudioOverrideKind.MEDIA_PROVIDER, "Fal Flux"),
            ),
    )

@Preview(showBackground = true, name = "Studio Options - Image (Light)", heightDp = 920)
@Composable
fun PreviewStudioOptionsImage() {
    val state =
        StudioUiState(
            mediaType = StudioMediaTypeUi.IMAGE,
            templates = previewImageTemplates,
            selectedTemplateId = "1",
            settings = StudioImageSettingsUi(),
            capabilities = previewStudioCapabilities,
            continualMode = false,
            resolvedModelTypeLabel = "Image Generation",
        )
    EnclaveTheme(darkTheme = false) {
        Box(modifier = Modifier.background(EnclaveThemeAccessor.colors.surfaceRaised)) {
            StudioOptionsSheetContent(
                state = state,
                onDismiss = {},
                onUpdateSettings = {},
                onContinualModeChange = {},
                onMediaTypeChange = {},
                onTemplateSelected = {},
                onOpenModelPicker = {},
                onStageModelSelection = {},
                onConfirmModelSelection = {},
                onCancelModelPicker = {},
            )
        }
    }
}

@Preview(showBackground = true, name = "Studio Options - Image (Dark)", heightDp = 920)
@Composable
fun PreviewStudioOptionsImageDark() {
    val state =
        StudioUiState(
            mediaType = StudioMediaTypeUi.IMAGE,
            templates = previewImageTemplates,
            selectedTemplateId = "1",
            settings = StudioImageSettingsUi(),
            capabilities = previewStudioCapabilities,
            continualMode = false,
            resolvedModelTypeLabel = "Image Generation",
        )
    EnclaveTheme(darkTheme = true) {
        Box(modifier = Modifier.background(EnclaveThemeAccessor.colors.surfaceRaised)) {
            StudioOptionsSheetContent(
                state = state,
                onDismiss = {},
                onUpdateSettings = {},
                onContinualModeChange = {},
                onMediaTypeChange = {},
                onTemplateSelected = {},
                onOpenModelPicker = {},
                onStageModelSelection = {},
                onConfirmModelSelection = {},
                onCancelModelPicker = {},
            )
        }
    }
}

@Preview(showBackground = true, name = "Studio Options - Music", heightDp = 520)
@Composable
fun PreviewStudioOptionsMusic() {
    val state =
        StudioUiState(
            mediaType = StudioMediaTypeUi.MUSIC,
        )
    EnclaveTheme {
        Box(modifier = Modifier.background(EnclaveThemeAccessor.colors.surfaceRaised)) {
            StudioOptionsSheetContent(
                state = state,
                onDismiss = {},
                onUpdateSettings = {},
                onContinualModeChange = {},
                onMediaTypeChange = {},
                onTemplateSelected = {},
                onOpenModelPicker = {},
                onStageModelSelection = {},
                onConfirmModelSelection = {},
                onCancelModelPicker = {},
            )
        }
    }
}

@Preview(showBackground = true, name = "Studio Options - Model Picker", heightDp = 920)
@Composable
fun PreviewStudioOptionsModelPicker() {
    val state =
        StudioUiState(
            mediaType = StudioMediaTypeUi.IMAGE,
            isModelPickerVisible = true,
            selectedModelIdInPicker = "fal-2",
            modelPickerAssets = previewPickerAssets,
            activeModelDisplayName = "Default Image",
            resolvedModelTypeLabel = "Image Generation",
        )
    EnclaveTheme {
        Box(modifier = Modifier.background(EnclaveThemeAccessor.colors.surfaceRaised)) {
            StudioOptionsSheetContent(
                state = state,
                onDismiss = {},
                onUpdateSettings = {},
                onContinualModeChange = {},
                onMediaTypeChange = {},
                onTemplateSelected = {},
                onOpenModelPicker = {},
                onStageModelSelection = {},
                onConfirmModelSelection = {},
                onCancelModelPicker = {},
            )
        }
    }
}

@Preview(showBackground = true, name = "Studio Options - Empty Catalog", heightDp = 760)
@Composable
fun PreviewStudioOptionsEmptyCatalog() {
    val state =
        StudioUiState(
            mediaType = StudioMediaTypeUi.IMAGE,
            isModelPickerVisible = true,
            selectedModelIdInPicker = null,
            modelPickerAssets = StudioCapablePresetsUi.EMPTY,
            resolvedModelTypeLabel = "Image Generation",
        )
    EnclaveTheme {
        Box(modifier = Modifier.background(EnclaveThemeAccessor.colors.surfaceRaised)) {
            StudioOptionsSheetContent(
                state = state,
                onDismiss = {},
                onUpdateSettings = {},
                onContinualModeChange = {},
                onMediaTypeChange = {},
                onTemplateSelected = {},
                onOpenModelPicker = {},
                onStageModelSelection = {},
                onConfirmModelSelection = {},
                onCancelModelPicker = {},
            )
        }
    }
}
