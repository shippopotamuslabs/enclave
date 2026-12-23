package com.browntowndev.enclave.core.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.browntowndev.enclave.core.ui.R
import com.browntowndev.enclave.core.ui.component.ShimmerText
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDisabledActionTooltip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.rememberEnclaveDisabledClick
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveGlassBarColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveGlassEffect
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveNeoTokens
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.application.port.media.SpeechState
import com.browntowndev.enclave.application.port.media.isActiveCaptureInput
import com.browntowndev.enclave.application.port.media.isActiveVoiceInput
import com.browntowndev.enclave.core.ui.theme.rememberGlassHazeState

/**
 * A universal container for input bars (Chat, Studio, etc.).
 * Handles the shared "premium" layout, including the bleed-to-bottom background,
 * navigation bar insets, and slot-based vertical structure.
 *
 * Neo-brutalist borders, shadows, and icon treatments are intentional for every Enclave
 * input dock built on this component; feature modules should not swap them for flat M3 chrome.
 */
@Composable
fun UniversalInputBar(
    modifier: Modifier = Modifier,
    backgroundColor: Color = MaterialTheme.colorScheme.surface,
    shape: Shape = EnclaveNeoTokens.inputBarShape,
    attachmentContent: (@Composable ColumnScope.() -> Unit)? = null,
    inputContent: @Composable ColumnScope.() -> Unit,
    actionContent: (@Composable RowScope.() -> Unit)? = null,
    trailingAction: @Composable (RowScope.() -> Unit)? = null,
    isExpanded: Boolean = false,
    maxHeightCollapsed: androidx.compose.ui.unit.Dp = 200.dp,
) {
    val focusManager = LocalFocusManager.current
    val borderColor = enclaveBorderColor()
    val glass = EnclaveThemeAccessor.glass
    val hazeState = rememberGlassHazeState()

    // Surface matches the bar face so the dock reads full-bleed edge-to-edge.
    // In glass mode the face is transparent (ENC-426, mirroring
    // EnclaveAppBarChrome): the bottom-bar tint must composite over the
    // haze source behind the dock, not over this Surface — with an opaque
    // face the pending-presentation underlay in enclaveGlassEffect would
    // tint over the face itself (white tint over white surface in light
    // mode) and read as no glass at all. Content color stays frozen to
    // the solid face's pairing so children keep today's colors.
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = enclaveGlassBarColor(backgroundColor),
        contentColor = contentColorFor(backgroundColor),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .then(
                        if (hazeState != null) {
                            Modifier.enclaveGlassEffect(glass.bottomBar)
                        } else {
                            Modifier.enclaveSurface(
                                backgroundColor = backgroundColor,
                                borderColor = borderColor,
                                withShadow = false,
                                shape = shape,
                            )
                        },
                    ),
        ) {
            UniversalInputBarBody(
                universalInputBarBodyArgs = UniversalInputBarBodyArgs(
                    attachmentContent = attachmentContent,
                    inputContent = inputContent,
                    actionContent = actionContent,
                    trailingAction = trailingAction,
                    isExpanded = isExpanded,
                    maxHeightCollapsed = maxHeightCollapsed,
                ),
            )
        }
    }
}

private data class UniversalInputBarBodyArgs(
    val attachmentContent: (@Composable ColumnScope.() -> Unit)?,
    val inputContent: @Composable ColumnScope.() -> Unit,
    val actionContent: (@Composable RowScope.() -> Unit)?,
    val trailingAction: (@Composable (RowScope.() -> Unit)?),
    val isExpanded: Boolean,
    val maxHeightCollapsed: androidx.compose.ui.unit.Dp,
)

@Composable
private fun UniversalInputBarBody(
    universalInputBarBodyArgs: UniversalInputBarBodyArgs,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)),
    ) {
                val density = LocalDensity.current
                val attachmentHeightState = remember { mutableStateOf(0.dp) }
                val inputHeightState = remember { mutableStateOf(0.dp) }
                val inputScrollState = rememberScrollState()

                LaunchedEffect(inputHeightState.value) {
                    inputScrollState.scrollTo(Int.MAX_VALUE)
                }

                val expandFractionState = rememberInputBarExpandFraction(universalInputBarBodyArgs.isExpanded)

                InputBarLayoutBox(
                    contents =
                        InputBarContents(
                            attachmentContent = universalInputBarBodyArgs.attachmentContent,
                            inputContent = universalInputBarBodyArgs.inputContent,
                            actionContent = universalInputBarBodyArgs.actionContent,
                            trailingAction = universalInputBarBodyArgs.trailingAction,
                        ),
                    states =
                        InputBarLayoutStates(
                            density = density,
                            inputScrollState = inputScrollState,
                            attachmentHeightState = attachmentHeightState,
                            inputHeightState = inputHeightState,
                            expandFractionState = expandFractionState,
                        ),
                    isExpanded = universalInputBarBodyArgs.isExpanded,
                    maxHeightCollapsed = universalInputBarBodyArgs.maxHeightCollapsed,
                )
            }
}

private class InputBarContents(
    val attachmentContent: (@Composable ColumnScope.() -> Unit)?,
    val inputContent: @Composable ColumnScope.() -> Unit,
    val actionContent: (@Composable RowScope.() -> Unit)?,
    val trailingAction: (@Composable (RowScope.() -> Unit)?),
)

private class InputBarLayoutStates(
    val density: androidx.compose.ui.unit.Density,
    val inputScrollState: androidx.compose.foundation.ScrollState,
    val attachmentHeightState: androidx.compose.runtime.MutableState<androidx.compose.ui.unit.Dp>,
    val inputHeightState: androidx.compose.runtime.MutableState<androidx.compose.ui.unit.Dp>,
    val expandFractionState: androidx.compose.runtime.State<Float>,
)

@Composable
private fun InputBarLayoutBox(
    contents: InputBarContents,
    states: InputBarLayoutStates,
    isExpanded: Boolean,
    maxHeightCollapsed: androidx.compose.ui.unit.Dp,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .layout { measurable, constraints ->
                    // Height sizing lives in the Layout phase (ENC-1097):
                    // attachmentHeight and inputHeight are written from
                    // onSizeChanged, and expandFraction is animation
                    // state. Reading all three here, instead of in
                    // Composition, keeps those writes from invalidating
                    // the Composition that sizes this node. The policy
                    // itself is the pure helper in InputBarLayoutMetrics.
                    // No attachment content means an effective attachment
                    // height of 0, applied here instead of as a
                    // Composition-phase state write.
                    val targetConstraints =
                        resolveInputBarHeightConstraints(
                            constraints = constraints,
                            attachmentHeight =
                                if (contents.attachmentContent != null) states.attachmentHeightState.value else 0.dp,
                            inputHeight = states.inputHeightState.value,
                            maxHeightCollapsed = maxHeightCollapsed,
                            expandFraction = states.expandFractionState.value,
                        )
                    val placeable = measurable.measure(targetConstraints)
                    layout(placeable.width, placeable.height) {
                        placeable.placeRelative(0, 0)
                    }
                }.padding(start = 16.dp, end = 16.dp),
    ) {
        // TOP CONTENT (Pinned attachments + Scrollable input). The
        // fill-vs-wrap choice is deferred to the Layout phase
        // (ENC-1104) so expandFraction ticks relayout this subtree
        // instead of recomposing it.
        InputBarTopContent(
            inputBarTopContentArgs = InputBarTopContentArgs(
                attachmentContent = contents.attachmentContent,
                inputContent = contents.inputContent,
                inputScrollState = states.inputScrollState,
                isExpanded = isExpanded,
                expandFractionState = states.expandFractionState,
                sizeCallbacks = InputBarSizeCallbacks(
                    onAttachmentChanged = { states.attachmentHeightState.value = with(states.density) { it.height.toDp() } },
                    onInputChanged = { states.inputHeightState.value = with(states.density) { it.height.toDp() } },
                ),
            ),
        )
        InputBarBottomActions(actionContent = contents.actionContent, trailingAction = contents.trailingAction)
    }
}

@Composable
private fun rememberInputBarExpandFraction(isExpanded: Boolean): androidx.compose.runtime.State<Float> =
    animateFloatAsState(
        targetValue = if (isExpanded) 1f else 0f,
        animationSpec =
            spring(
                dampingRatio = 1.0f,
                stiffness = 400.0f,
            ),
        label = "expandFraction",
    )

private class InputBarSizeCallbacks(
    val onAttachmentChanged: (androidx.compose.ui.unit.IntSize) -> Unit,
    val onInputChanged: (androidx.compose.ui.unit.IntSize) -> Unit,
)

private data class InputBarTopContentArgs(
    val attachmentContent: (@Composable ColumnScope.() -> Unit)?,
    val inputContent: @Composable ColumnScope.() -> Unit,
    val inputScrollState: androidx.compose.foundation.ScrollState,
    val isExpanded: Boolean,
    val expandFractionState: androidx.compose.runtime.State<Float>,
    val sizeCallbacks: InputBarSizeCallbacks,
)

@Composable
private fun InputBarTopContent(
    inputBarTopContentArgs: InputBarTopContentArgs,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(
                    top = InputBarLayoutMetrics.topPadding,
                    bottom = InputBarLayoutMetrics.bottomRowReserve,
                ).inputBarExpandHeight(isExpandedTarget =
                    inputBarTopContentArgs.isExpanded) { inputBarTopContentArgs.expandFractionState.value },
        verticalArrangement = Arrangement.Top,
    ) {
        InputBarAttachmentSection(
            attachmentContent = inputBarTopContentArgs.attachmentContent,
            onSizeChanged = inputBarTopContentArgs.sizeCallbacks.onAttachmentChanged,
        )
        InputBarScrollableInput(
            inputScrollState = inputBarTopContentArgs.inputScrollState,
            onSizeChanged = inputBarTopContentArgs.sizeCallbacks.onInputChanged,
            inputContent = inputBarTopContentArgs.inputContent,
        )
    }
}

@Composable
private fun InputBarAttachmentSection(
    attachmentContent: (@Composable ColumnScope.() -> Unit)?,
    onSizeChanged: (androidx.compose.ui.unit.IntSize) -> Unit,
) {
    if (attachmentContent != null) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged(onSizeChanged),
        ) {
            attachmentContent()
        }
    }
}

@Composable
private fun ColumnScope.InputBarScrollableInput(
    inputScrollState: androidx.compose.foundation.ScrollState,
    onSizeChanged: (androidx.compose.ui.unit.IntSize) -> Unit,
    inputContent: @Composable ColumnScope.() -> Unit,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(inputScrollState),
    ) {
        Box(modifier = Modifier.onSizeChanged(onSizeChanged)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .padding(bottom = 8.dp),
                ) {
                    inputContent()
                }
            }
        }
    }
}

@Composable
private fun BoxScope.InputBarBottomActions(
    actionContent: (@Composable RowScope.() -> Unit)?,
    trailingAction: (@Composable (RowScope.() -> Unit)?),
) {
    Row(
        modifier =
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .animateContentSize()
                .padding(bottom = InputBarLayoutMetrics.actionRowBottomPadding)
                .heightIn(
                    min =
                        if (actionContent != null) {
                            InputBarLayoutMetrics.actionRowHeight
                        } else {
                            0.dp
                        },
                ),
        verticalAlignment = Alignment.Bottom,
    ) {
        if (actionContent != null) {
            actionContent()

            if (trailingAction != null) {
                Spacer(Modifier.width(InputBarLayoutMetrics.trailingActionReserve))
            }
        }
    }

    if (trailingAction != null) {
        Row(
            modifier =
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(bottom = InputBarLayoutMetrics.actionRowBottomPadding)
                    .heightIn(min = InputBarLayoutMetrics.actionRowHeight),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.End,
        ) {
            this@Row.trailingAction()
        }
    }
}

/**
 * Layout-phase equivalent of the former Composition-phase choice between
 * `Modifier.fillMaxHeight()` and `Modifier.wrapContentHeight()` (ENC-1104).
 * The fraction lambda is read inside [layout], so expand animation ticks
 * invalidate layout for this subtree instead of recomposing it. The
 * fill-vs-wrap policy itself is the pure helpers in
 * InputBarLayoutMetrics, alongside the outer height policy, so this
 * lambda only resolves, measures, and places.
 */
private fun Modifier.inputBarExpandHeight(
    isExpandedTarget: Boolean,
    expandFraction: () -> Float,
): Modifier =
    layout { measurable, constraints ->
        val fillHeight = resolveInputBarExpandFillHeight(isExpandedTarget, expandFraction())
        val targetConstraints =
            resolveInputBarExpandHeightConstraints(constraints, fillHeight)
        val placeable = measurable.measure(targetConstraints)
        val placement =
            resolveInputBarExpandPlacement(constraints, fillHeight, placeable.height)
        layout(placeable.width, placement.reportedHeight) {
            placeable.placeRelative(0, placement.yOffset)
        }
    }

/**
 * Semantic tint role for [StandardTrailingAction] — the ENC-976 all-naked
 * composer tint policy, encoded once here instead of as raw colors at each
 * call site. [StandardTrailingAction] resolves the role against
 * [MaterialTheme.colorScheme]; disabled actions always fall back to the
 * resting color at the standard disabled alpha, whatever the role.
 */
enum class StandardTrailingActionTint {
    /** Whitish onSurface — resting actions (mic, expand). */
    Resting,

    /** Primary — the send action and the enabled live-voice action (primary marks primary/active actions under the §2 bar rule). */
    Primary,

    /** Error — the stop action while recording or generating. */
    Error,
}

/** Resolves a [StandardTrailingActionTint] role to the icon tint for the current enabled state. */
@Composable
private fun StandardTrailingActionTint.resolvedIconTint(enabled: Boolean): Color {
    val colorScheme = MaterialTheme.colorScheme
    if (!enabled) return colorScheme.onSurface.copy(alpha = 0.38f)
    return when (this) {
        StandardTrailingActionTint.Resting -> colorScheme.onSurface
        StandardTrailingActionTint.Primary -> colorScheme.primary
        StandardTrailingActionTint.Error -> colorScheme.error
    }
}

/**
 * Naked trailing action for [UniversalInputBar]'s trailingAction slot
 * (send / mic / stop / live-voice / expand). Sean's all-naked composer call
 * (ENC-976, Dec 16 2026, chosen from rendered mockups) retired the last
 * composer container exception: these actions draw NO container — no fill,
 * no border, no shadow — and the icon tint alone carries the state.
 * Callers pick a semantic [StandardTrailingActionTint] role; the tint
 * policy itself lives in this component, not at the call sites.
 *
 * This is the composer member of the bar-icon family: the same naked
 * treatment as `EnclaveIconButton`'s default, at the larger
 * trailing-action size. For top bars, headers, and row overflow icons use
 * `EnclaveIconButton` directly.
 */
@Composable
fun StandardTrailingAction(
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: StandardTrailingActionTint = StandardTrailingActionTint.Resting,
    description: String? = null,
) {
    EnclaveIconButton(
        onClick = onClick,
        icon = icon,
        contentDescription = description,
        modifier = modifier,
        enabled = enabled,
        size = EnclaveNeoTokens.trailingActionSize,
        backgroundColor = null,
        iconTint = tint.resolvedIconTint(enabled),
    )
}

/**
 * Painter overload of the naked trailing action for [UniversalInputBar]'s
 * trailingAction slot; same contract as the ImageVector overload
 * (ENC-976): no container, state carried by the icon tint alone.
 */
@Composable
fun StandardTrailingAction(
    painter: androidx.compose.ui.graphics.painter.Painter,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: StandardTrailingActionTint = StandardTrailingActionTint.Resting,
    description: String? = null,
) {
    EnclaveIconButton(
        onClick = onClick,
        icon = painter,
        contentDescription = description,
        modifier = modifier,
        enabled = enabled,
        size = EnclaveNeoTokens.trailingActionSize,
        backgroundColor = null,
        iconTint = tint.resolvedIconTint(enabled),
    )
}

/**
 * A shared placeholder that handles the transitions between idle, preparing, listening, and transcribing states.
 */
@Composable
fun UniversalVoicePromptPlaceholder(
    speechState: SpeechState,
    idlePlaceholder: String = "Enter the Enclave",
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        AnimatedContent(
            targetState = speechState,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "PlaceholderTransition",
            contentKey = { it::class },
        ) { target ->
            when (target) {
                is SpeechState.ModelLoading -> {
                    Text(
                        text = "Preparing microphone...",
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                is SpeechState.Transcribing -> {
                    ShimmerText(
                        text = "Transcribing...",
                        baseColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        highlightColor = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
                    )
                }
                is SpeechState.Listening -> {
                    Box(
                        modifier =
                            Modifier
                                .height(50.dp)
                                .fillMaxWidth()
                                .padding(end = 48.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        SoundWave(state = target)
                    }
                }
                // ENC-1166: cumulative interim transcript in the same
                // placeholder slot while the microphone stays hot.
                is SpeechState.Partial -> {
                    Text(
                        text = target.text,
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                else -> {
                    Text(
                        text = idlePlaceholder,
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * A shared trailing action that handles swapping between Mic, Send, and Stop buttons
 * based on the current speech and generation states.
 */
@Suppress("CyclomaticComplexMethod", "LongParameterList")
@Composable
fun UniversalVoiceTrailingAction(
    inputText: String,
    speechState: SpeechState,
    isGenerating: Boolean,
    canStop: Boolean,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
    onMicClick: () -> Unit,
    modifier: Modifier = Modifier,
    isGlobalInferenceBlocked: Boolean = false,
    hasSendableContent: Boolean = inputText.isNotBlank(),
    onCollapse: (() -> Unit)? = null,
    onLiveVoiceClick: (() -> Unit)? = null,
    isLiveVoiceEnabled: Boolean = true,
    isExpanded: Boolean = false,
    onExpandToggle: (() -> Unit)? = null,
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    if (speechState is SpeechState.Transcribing) {
        VoiceTrailingProgressIndicator(modifier = modifier)
    } else {
        val isRecording = voiceIsRecording(speechState)
        val isSending = voiceIsSending(hasSendableContent, isGenerating, speechState)
        val showLiveVoiceButton = voiceShowsLiveButton(onLiveVoiceClick, isSending, isGenerating, speechState)

        Row(
            modifier = modifier.animateContentSize(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VoiceExpandToggleAction(
                visible = isSending && onExpandToggle != null,
                isExpanded = isExpanded,
                onExpandToggle = {
                    if (isExpanded) focusManager.clearFocus()
                    onExpandToggle?.invoke()
                },
            )
            AnimatedContent(
                targetState = isSending,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "SendMicTransition",
            ) { sending ->
                VoiceSendMicAction(
                    voiceSendMicActionArgs = VoiceSendMicActionArgs(
                        sending = sending,
                        isGenerating = isGenerating,
                        isRecording = isRecording,
                        canStop = canStop,
                        isGlobalInferenceBlocked = isGlobalInferenceBlocked,
                        onStop = onStop,
                        onMicClick = onMicClick,
                        onSendAction = {
                        keyboardController?.hide()
                        focusManager.clearFocus()
                        onCollapse?.invoke()
                        onSend(inputText)
                    },
                    ),
                )
            }

            if (showLiveVoiceButton) {
                VoiceLiveActionButton(
                    isLiveVoiceEnabled = isLiveVoiceEnabled,
                    onLiveVoiceClick = onLiveVoiceClick,
                )
            }
        }
    }
}

private fun voiceIsRecording(speechState: SpeechState): Boolean = speechState.isActiveCaptureInput

private fun voiceIsSending(
    hasSendableContent: Boolean,
    isGenerating: Boolean,
    speechState: SpeechState,
): Boolean = hasSendableContent && !isGenerating && !speechState.isActiveVoiceInput

private fun voiceShowsLiveButton(
    onLiveVoiceClick: (() -> Unit)?,
    isSending: Boolean,
    isGenerating: Boolean,
    speechState: SpeechState,
): Boolean =
    onLiveVoiceClick != null &&
        !isSending &&
        !isGenerating &&
        !speechState.isActiveVoiceInput

private fun voiceActionIcon(
    isGenerating: Boolean,
    isRecording: Boolean,
    sending: Boolean,
): androidx.compose.ui.graphics.vector.ImageVector =
    when {
        isGenerating || isRecording -> Icons.Default.Stop
        sending -> Icons.AutoMirrored.Filled.Send
        else -> Icons.Default.Mic
    }

private fun voiceActionTintRole(
    isRecording: Boolean,
    isGenerating: Boolean,
    sending: Boolean,
): StandardTrailingActionTint =
    when {
        isRecording || isGenerating -> StandardTrailingActionTint.Error
        sending -> StandardTrailingActionTint.Primary
        else -> StandardTrailingActionTint.Resting
    }

private fun voiceActionDescription(
    isGenerating: Boolean,
    isRecording: Boolean,
    sending: Boolean,
): String =
    when {
        isGenerating || isRecording -> "Stop"
        sending -> "Send"
        else -> "Voice input"
    }

private fun voiceActionEnabled(
    isGenerating: Boolean,
    isRecording: Boolean,
    canStop: Boolean,
    sending: Boolean,
    isGlobalInferenceBlocked: Boolean,
): Boolean {
    val stopEnabled = (isGenerating && canStop) || isRecording
    val micEnabled = !isGenerating && !isRecording && !isGlobalInferenceBlocked
    val sendEnabled = sending && !isGenerating && !isRecording && !isGlobalInferenceBlocked
    return stopEnabled || micEnabled || sendEnabled
}

@Composable
private fun VoiceTrailingProgressIndicator(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.size(EnclaveNeoTokens.trailingActionSize),
        contentAlignment = Alignment.Center,
    ) {
        EnclaveCircularProgressIndicator(modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun VoiceExpandToggleAction(
    visible: Boolean,
    isExpanded: Boolean,
    onExpandToggle: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + expandHorizontally(),
        exit = fadeOut() + shrinkHorizontally(),
    ) {
        val expandCollapseIcon =
            painterResource(
                id = if (isExpanded) R.drawable.collapse_content else R.drawable.expand_content,
            )
        StandardTrailingAction(
            painter = expandCollapseIcon,
            onClick = onExpandToggle,
            description = if (isExpanded) "Collapse" else "Expand",
        )
    }
}

private data class VoiceSendMicActionArgs(
    val sending: Boolean,
    val isGenerating: Boolean,
    val isRecording: Boolean,
    val canStop: Boolean,
    val isGlobalInferenceBlocked: Boolean,
    val onStop: () -> Unit,
    val onMicClick: () -> Unit,
    val onSendAction: () -> Unit,
)

@Composable
private fun VoiceSendMicAction(
    voiceSendMicActionArgs: VoiceSendMicActionArgs,
) {
    // Naked treatment (ENC-976): no container carries the state,
    // so the icon tint does — the role picks error for the stop
    // action while recording/generating, primary for send, and
    // resting for the mic; StandardTrailingAction resolves it.
    StandardTrailingAction(
        onClick = {
            when {
                voiceSendMicActionArgs.isGenerating -> if (voiceSendMicActionArgs.canStop) voiceSendMicActionArgs.onStop()
                voiceSendMicActionArgs.isRecording -> voiceSendMicActionArgs.onMicClick()
                voiceSendMicActionArgs.sending -> voiceSendMicActionArgs.onSendAction()
                else -> voiceSendMicActionArgs.onMicClick()
            }
        },
        icon = voiceActionIcon(voiceSendMicActionArgs.isGenerating, voiceSendMicActionArgs.isRecording, voiceSendMicActionArgs.sending),
        enabled =
            voiceActionEnabled(voiceSendMicActionArgs
                
                
                
                .isGenerating, voiceSendMicActionArgs
                
                
                .isRecording, voiceSendMicActionArgs
                .canStop, voiceSendMicActionArgs.sending, voiceSendMicActionArgs.isGlobalInferenceBlocked),
        tint = voiceActionTintRole(voiceSendMicActionArgs.isRecording, voiceSendMicActionArgs.isGenerating, voiceSendMicActionArgs.sending),
        description =
            voiceActionDescription(voiceSendMicActionArgs.isGenerating, voiceSendMicActionArgs.isRecording, voiceSendMicActionArgs.sending),
    )
}

@Composable
private fun VoiceLiveActionButton(
    isLiveVoiceEnabled: Boolean,
    onLiveVoiceClick: (() -> Unit)?,
) {
    EnclaveDisabledActionTooltip(
        enabled = isLiveVoiceEnabled,
        disabledReason = if (isLiveVoiceEnabled) null else "Assign a Live Voice provider in Settings",
    ) {
        val handleLiveVoiceClick =
            rememberEnclaveDisabledClick(
                enabled = isLiveVoiceEnabled,
                onEnabledClick = { onLiveVoiceClick?.invoke() },
            )
        StandardTrailingAction(
            onClick = handleLiveVoiceClick,
            icon = Icons.Default.GraphicEq,
            enabled = isLiveVoiceEnabled,
            // Enabled live voice is the active-state case of the
            // §2 bar rule: the Primary role, still naked
            // (ENC-976). Disabled keeps the standard alpha.
            tint = StandardTrailingActionTint.Primary,
            description = "Live voice",
        )
    }
}

private const val SOUND_WAVE_HISTORY_SIZE = 100

@Composable
fun SoundWave(
    state: SpeechState.Listening,
    modifier: Modifier = Modifier,
) {
    val history = remember { WaveformHistory(SOUND_WAVE_HISTORY_SIZE) }
    val primaryColor = MaterialTheme.colorScheme.primary
    val silenceColor = MaterialTheme.colorScheme.surfaceVariant

    LaunchedEffect(state.volume) {
        val amplified = (state.volume * 8f).coerceIn(0f, 1f)
        // Each emission is recorded twice, matching the previous append.
        history.append(amplified)
        history.append(amplified)
    }

    Canvas(
        modifier = modifier.fillMaxSize(),
    ) {
        val barStepPx =
            waveformBarStepPx(WaveformBarMetrics.barWidth.toPx(), WaveformBarMetrics.spacing.toPx())
        val maxBars = waveformMaxBars(size.width, barStepPx, minimumOne = false)
        val displayCount = minOf(history.size, maxBars)
        val windowStart = history.windowStart(displayCount)

        drawWaveformBars(
            displayCount = displayCount,
            activeColor = primaryColor,
            silenceColor = silenceColor,
        ) { index ->
            history[windowStart + index]
        }
    }
}

/**
 * A standardized thumbnail for image or video attachments in an input bar.
 */
@Composable
fun UniversalImageAttachment(
    uri: String,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    isVideo: Boolean = false,
) {
    Box(
        modifier =
            modifier
                .size(80.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        if (isVideo) {
            VideoThumbnail(
                videoUri = uri,
                contentDescription = contentDescription ?: "Reference video thumbnail",
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            AsyncImage(
                model = uri,
                contentDescription = contentDescription ?: "Attached image preview",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }

        Surface(
            color = Color.Black.copy(alpha = 0.6f),
            shape = CircleShape,
            modifier =
                Modifier
                    .padding(4.dp)
                    .size(24.dp)
                    .align(Alignment.TopEnd)
                    .clip(CircleShape)
                    .clickable(onClick = onClear),
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Clear attachment",
                tint = Color.White,
                modifier = Modifier.padding(4.dp),
            )
        }
    }
}
