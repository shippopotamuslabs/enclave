package com.browntowndev.enclave.core.ui.component

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveGlassBarColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveGlassEffect
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveNeoTokens
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.rememberGlassHazeState

/**
 * A universal container for input bars (Chat, Studio, etc.).
 * Handles the shared "premium" layout, including the bleed-to-bottom background,
 * navigation bar insets, and slot-based vertical structure.
 *
 * Neo-brutalist borders, shadows, and icon treatments are intentional for every Enclave
 * input dock built on this component; feature modules should not swap them for flat M3 chrome.
 */
// ENC-943 (LongParameterList, 9 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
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
