package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveNeoTokens
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

@Composable
fun enclaveBorderColor(): Color = EnclaveThemeAccessor.colors.borderStrong

@Composable
fun enclaveShadowColor(): Color = EnclaveThemeAccessor.elevations.hardShadowColor

/**
 * Blur-over-content effect driven by the active spec's glass tokens.
 * No-op when the spec disables glass or no [hazeState] is supplied, so callers
 * render solid chrome under opaque specs without branching on theme family.
 */
@Composable
fun Modifier.enclaveGlassEffect(hazeState: HazeState?): Modifier {
    val glass = EnclaveThemeAccessor.glass
    if (!glass.enabled || hazeState == null) {
        return this
    }
    return hazeEffect(state = hazeState) {
        blurRadius = glass.blurRadius
        tints = listOf(HazeTint(glass.tint))
        noiseFactor = glass.noiseFactor
    }
}

@Composable
fun enclaveButtonShadowOffset(): Dp =
    if (EnclaveThemeAccessor.elevations.useHardShadow) {
        EnclaveThemeAccessor.elevations.buttonShadowOffset
    } else {
        0.dp
    }

/**
 * Solid offset fill behind the node (neo hard shadow, no blur).
 * Apply before [background] so the face paints on top.
 */
fun Modifier.enclaveHardShadow(
    offset: Dp = EnclaveNeoTokens.buttonShadowOffsetLight,
    color: Color,
    shape: Shape = EnclaveNeoTokens.shape,
): Modifier =
    drawBehind {
        val offsetPx = offset.toPx()
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = Path().apply { addOutline(outline) }
        withTransform({ translate(left = offsetPx, top = offsetPx) }) {
            drawPath(path, color)
        }
    }

fun Modifier.enclaveBorder(
    width: Dp = EnclaveNeoTokens.borderWidth,
    color: Color,
    shape: Shape = EnclaveNeoTokens.shape,
): Modifier = border(width, color, shape)

/**
 * Spec-policy surface (ENC-39, UI_DESIGN_SPEC §1.4.4): a border is drawn iff
 * the spec's [com.browntowndev.enclave.core.ui.theme.EnclaveSurfacePolicy]
 * default width is positive (Neo — always bordered, exactly as before) or
 * [outlined] is true (Tonal outlined: policy width in `borderSubtle` unless
 * the caller passes an explicit [borderColor]). A null [borderColor] falls
 * back to `borderStrong` under Neo and `borderSubtle` under Tonal.
 */
@Composable
fun Modifier.enclaveSurface(
    backgroundColor: Color,
    borderColor: Color? = null,
    withShadow: Boolean = false,
    shadowColor: Color = EnclaveThemeAccessor.elevations.hardShadowColor,
    shadowOffset: Dp = EnclaveThemeAccessor.elevations.buttonShadowOffset,
    shape: Shape = EnclaveThemeAccessor.shapes.panel,
    outlined: Boolean = false,
): Modifier {
    val elevations = EnclaveThemeAccessor.elevations
    val policy = EnclaveThemeAccessor.surfacePolicy
    val shadowed =
        if (withShadow && elevations.useHardShadow) {
            enclaveHardShadow(offset = shadowOffset, color = shadowColor, shape = shape)
        } else {
            this
        }
    val filled = shadowed.background(backgroundColor, shape)
    val drawBorder = outlined || policy.defaultBorderWidth > 0.dp
    if (!drawBorder) {
        return filled
    }
    val resolvedWidth = if (outlined) policy.outlinedBorderWidth else policy.defaultBorderWidth
    val resolvedColor =
        borderColor
            ?: if (policy.defaultBorderWidth == 0.dp) {
                EnclaveThemeAccessor.colors.borderSubtle
            } else {
                enclaveBorderColor()
            }
    return filled.enclaveBorder(width = resolvedWidth, color = resolvedColor, shape = shape)
}

/**
 * Filled surface with selective edges drawn (e.g. omit top border when flush under an app bar).
 * Same ENC-39 border policy as [enclaveSurface]: under Tonal nothing is drawn
 * unless [outlined] is true; under Neo edges draw exactly as before. A null
 * [borderWidth] resolves from the policy (Neo: `shapes.borderWidth`).
 */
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
    val policy = EnclaveThemeAccessor.surfacePolicy
    val drawBorder = outlined || policy.defaultBorderWidth > 0.dp
    val resolvedWidth =
        borderWidth
            ?: if (outlined) {
                policy.outlinedBorderWidth
            } else {
                policy.defaultBorderWidth
            }
    val resolvedColor =
        borderColor
            ?: if (policy.defaultBorderWidth == 0.dp) {
                EnclaveThemeAccessor.colors.borderSubtle
            } else {
                enclaveBorderColor()
            }
    val filled = background(backgroundColor, shape)
    if (!drawBorder) {
        return filled
    }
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
