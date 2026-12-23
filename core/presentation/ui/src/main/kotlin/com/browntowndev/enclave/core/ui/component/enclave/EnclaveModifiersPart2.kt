package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Indication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.backgroundColor
import androidx.compose.ui.semantics.shape
import androidx.compose.ui.unit.Dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Filled surface with selective edges drawn (e.g. omit top border when flush under an app bar).
 * Same ENC-39 border policy as [enclaveSurface] via [resolveSurfaceBorder]:
 * under Tonal nothing is drawn unless [outlined] is true; under Neo edges
 * draw exactly as before. A null [borderWidth] resolves from the policy.
 *
 * Remains a composable factory (ENC-1114 remainder): its only call sites
 * are the two `PromptHeaderDivider` states, so the never-skipped cost is
 * not at surface fan-out; migrating it in this change would exceed the
 * diff budget already spent on [enclaveSurface].
 */
// ENC-943 (LongParameterList, 9 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
@Composable
fun Modifier.enclaveSurfaceEdges(
    backgroundColor: Color,
    borderColor: Color? = null,
    shape: Shape = EnclaveThemeAccessor.shapes.panel,
    drawTop: Boolean = true,
    drawBottom: Boolean = true,
    drawStart: Boolean = true,
    drawEnd: Boolean = true,
    borderWidth: Dp? = null,
    outlined: Boolean = false,
): Modifier {
    val border =
        resolveSurfaceBorder(
            policy = EnclaveThemeAccessor.surfacePolicy,
            colors = EnclaveThemeAccessor.colors,
            outlined = outlined,
            borderColor = borderColor,
            explicitBorderWidth = borderWidth,
        )
    val filled = background(backgroundColor, shape)
    if (border == null) {
        return filled
    }
    val resolvedWidth = border.width
    val resolvedColor = border.color
    return filled.drawBehind {
        val stroke = resolvedWidth.toPx()
        val half = stroke / 2f
        if (drawTop) {
            drawLine(
                resolvedColor,
                Offset(0f, half),
                Offset(size.width, half),
                strokeWidth = stroke,
            )
        }
        if (drawBottom) {
            drawLine(
                resolvedColor,
                Offset(0f, size.height - half),
                Offset(size.width, size.height - half),
                strokeWidth = stroke,
            )
        }
        if (drawStart) {
            drawLine(
                resolvedColor,
                Offset(half, 0f),
                Offset(half, size.height),
                strokeWidth = stroke,
            )
        }
        if (drawEnd) {
            drawLine(
                resolvedColor,
                Offset(size.width - half, 0f),
                Offset(size.width - half, size.height),
                strokeWidth = stroke,
            )
        }
    }
}

internal data class EnclaveSurfaceClipClickableArgs(
    val indication: Indication? = null,
    val interactionSource: MutableInteractionSource? = null,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
    val backgroundColor: Color,
    val borderColor: Color?,
    val withShadow: Boolean,
    val shadowColor: Color? = null,
    val shadowOffset: Dp? = null,
    val outlined: Boolean = false,
)

/**
 * Shared surface-clip-clickable chain (ENC-40): [enclaveSurface] with [shape],
 * then `.clip(shape)` with the same value so the indication follows the
 * surface corner, then `clickable`. A null [indication] falls back to
 * [LocalIndication].current, matching clickable's default. The clip sits
 * after the surface (and its hard shadow) and before `clickable`, so the
 * shadow is not clipped while the indication drawn by `clickable` is.
 * Defaults mirror [enclaveSurface] (panel shape, elevation shadow) with
 * `enabled = true` and a null indication; a null [interactionSource] is
 * remembered internally. Null [shadowColor]/[shadowOffset] pass through
 * to the surface node, which resolves the same spec values in its draw
 * phase — one resolution path for every caller (review F4); callers
 * that pass explicit values keep them verbatim.
 */
@Composable
internal fun Modifier.enclaveSurfaceClipClickable(
    enclaveSurfaceClipClickableArgs: EnclaveSurfaceClipClickableArgs,
    shape: Shape = EnclaveThemeAccessor.shapes.panel,
): Modifier {
    val resolvedIndication = enclaveSurfaceClipClickableArgs.indication ?: LocalIndication.current
    val resolvedInteractionSource = enclaveSurfaceClipClickableArgs.interactionSource ?: remember { MutableInteractionSource() }
    return enclaveSurface(
        backgroundColor = enclaveSurfaceClipClickableArgs.backgroundColor,
        borderColor = enclaveSurfaceClipClickableArgs.borderColor,
        withShadow = enclaveSurfaceClipClickableArgs.withShadow,
        shadowColor = enclaveSurfaceClipClickableArgs.shadowColor,
        shadowOffset = enclaveSurfaceClipClickableArgs.shadowOffset,
        shape = shape,
        outlined = enclaveSurfaceClipClickableArgs.outlined,
    ).clip(shape).clickable(
        interactionSource = resolvedInteractionSource,
        indication = resolvedIndication,
        enabled = enclaveSurfaceClipClickableArgs.enabled,
        onClick = enclaveSurfaceClipClickableArgs.onClick,
    )
}
