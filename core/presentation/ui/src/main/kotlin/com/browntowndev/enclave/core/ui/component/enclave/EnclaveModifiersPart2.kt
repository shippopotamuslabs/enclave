package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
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
