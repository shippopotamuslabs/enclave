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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassStyle
import com.browntowndev.enclave.core.ui.theme.EnclaveSurfacePolicy
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveNeoTokens
import com.browntowndev.enclave.core.ui.theme.GlassStyleResolver
import com.browntowndev.enclave.core.ui.theme.rememberGlassHazeState
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.blur.hazeBlur

@Composable
fun enclaveBorderColor(): Color = EnclaveThemeAccessor.colors.borderStrong

@Composable
fun enclaveShadowColor(): Color = EnclaveThemeAccessor.elevations.hardShadowColor

/**
 * Blur-over-source effect for one spec glass role [style] (ENC-138): the
 * single spec-driven glass entry point. The Haze style is built only by
 * [GlassStyleResolver]. The glass gate is read internally via
 * [rememberGlassHazeState] (ENC-421 Chomp F3); no-op when glass does not
 * apply, so callers render solid chrome under opaque specs without
 * branching on theme family.
 *
 * Haze 2.2.0 (ENC-622): styles created with `HazeBlurStyle { }` compare by
 * identity, so the resolver output is hoisted with `remember(style)` —
 * one leaf per spec value, rebuilt only when the spec role changes.
 *
 * The spec tint is also drawn as an underlay beneath the blur node: on
 * the RenderScript path Haze 2.2 presents its blurred/tinted output only
 * after the asynchronous capture completes (pending captures draw
 * nothing), so without the underlay a not-yet-presented bar would show
 * the raw source behind it. When blur presentation lands it is opaque
 * over the captured source and covers the underlay, so completed frames
 * keep the single tint from the resolved style.
 */
@Composable
fun Modifier.enclaveGlassEffect(style: EnclaveGlassStyle): Modifier {
    val hazeState = rememberGlassHazeState() ?: return this
    val blurStyle = remember(style) { GlassStyleResolver.resolve(style) }
    return background(style.tint).hazeBlur(
        input = HazeInput.Sources(hazeState),
        style = blurStyle,
    )
}

/**
 * Background color for a glazed bar (ENC-426): transparent while the shared
 * glass gate is active so [enclaveGlassEffect] blurs the haze source behind
 * the bar, otherwise the caller's solid [solidColor]. Single owner for the
 * glass-or-solid choice `EnclaveAppBarChrome` and glazed section headers
 * (e.g. Studio's `PromptHeaderDivider`) previously re-derived per call site.
 */
@Composable
fun enclaveGlassBarColor(solidColor: Color): Color =
    if (rememberGlassHazeState() != null) Color.Transparent else solidColor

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

private data class ResolvedBorder(
    val width: Dp,
    val color: Color,
)

/**
 * Single border-policy resolution site for [enclaveSurface] and
 * [enclaveSurfaceEdges] (ENC-39 Chomp round 1): returns null when nothing
 * should be drawn (Tonal default), else the resolved (width, color).
 * Explicit [borderColor] and explicit [explicitBorderWidth] win; the
 * 0.dp-default sentinel picks `borderSubtle`, otherwise `borderStrong`.
 */
@Composable
private fun resolveSurfaceBorder(
    policy: EnclaveSurfacePolicy,
    outlined: Boolean,
    borderColor: Color?,
    explicitBorderWidth: Dp? = null,
): ResolvedBorder? {
    val isBorderlessDefault = policy.defaultBorderWidth == 0.dp
    if (!outlined && isBorderlessDefault) {
        return null
    }
    val width =
        explicitBorderWidth
            ?: if (outlined) {
                policy.outlinedBorderWidth
            } else {
                policy.defaultBorderWidth
            }
    val color =
        borderColor
            ?: if (isBorderlessDefault) {
                EnclaveThemeAccessor.colors.borderSubtle
            } else {
                EnclaveThemeAccessor.colors.borderStrong
            }
    return ResolvedBorder(width = width, color = color)
}

/**
 * Spec-policy surface (ENC-39, UI_DESIGN_SPEC §1.4.4): a border is drawn iff
 * the spec's [com.browntowndev.enclave.core.ui.theme.EnclaveSurfacePolicy]
 * default width is positive (Neo — always bordered, exactly as before) or
 * [outlined] is true (Tonal outlined: policy width in `borderSubtle` unless
 * the caller passes an explicit [borderColor]). A null [borderColor] falls
 * back to `borderStrong` under Neo and `borderSubtle` under Tonal.
 * Resolution lives in [resolveSurfaceBorder]; this keeps only rendering.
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
    val border = resolveSurfaceBorder(policy = policy, outlined = outlined, borderColor = borderColor)
        ?: return filled
    return filled.enclaveBorder(width = border.width, color = border.color, shape = shape)
}

/**
 * Canonical dropdown-menu surface (ENC-444): panel shape on
 * `surfaceRaised` with the spec border and the family elevation treatment
 * (hard shadow under Neo, none under Tonal — `enclaveSurface` resolves
 * both from the spec policy). Single owner for the menu chrome every
 * `DropdownMenu` in the app must use.
 */
@Composable
fun Modifier.enclaveMenuSurface(): Modifier =
    enclaveElevatedSurface(
        backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
        elevated = true,
    )

/**
 * Shared elevated surface (ENC-507 GC sweep): spec border plus the
 * standard hard-shadow treatment when [elevated], for call sites
 * that previously repeated the borderColor + shadowColor +
 * shadowOffset trio at every `enclaveSurface` call. Visuals are
 * identical to the explicit form (same resolved values).
 */
@Composable
fun Modifier.enclaveElevatedSurface(
    backgroundColor: Color,
    elevated: Boolean,
    shape: Shape = EnclaveThemeAccessor.shapes.panel,
): Modifier =
    enclaveSurface(
        backgroundColor = backgroundColor,
        borderColor = enclaveBorderColor(),
        withShadow = elevated,
        shadowColor = enclaveShadowColor(),
        shadowOffset = enclaveButtonShadowOffset(),
        shape = shape,
    )

/**
 * Filled surface with selective edges drawn (e.g. omit top border when flush under an app bar).
 * Same ENC-39 border policy as [enclaveSurface] via [resolveSurfaceBorder]:
 * under Tonal nothing is drawn unless [outlined] is true; under Neo edges
 * draw exactly as before. A null [borderWidth] resolves from the policy.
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
    val border =
        resolveSurfaceBorder(
            policy = policy,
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

/**
 * Shared surface-clip-clickable chain (ENC-40): [enclaveSurface] with [shape],
 * then `.clip(shape)` with the same value so the indication follows the
 * surface corner, then `clickable`. A null [indication] falls back to
 * [LocalIndication].current, matching clickable's default. The clip sits
 * after the surface (and its hard shadow) and before `clickable`, so the
 * shadow is not clipped while the indication drawn by `clickable` is.
 * Defaults mirror [enclaveSurface] (panel shape, elevation shadow) with
 * `enabled = true` and a null indication; a null [interactionSource] is
 * remembered internally.
 */
@Composable
internal fun Modifier.enclaveSurfaceClipClickable(
    shape: Shape = EnclaveThemeAccessor.shapes.panel,
    indication: Indication? = null,
    interactionSource: MutableInteractionSource? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
    backgroundColor: Color,
    borderColor: Color?,
    withShadow: Boolean,
    shadowColor: Color = enclaveShadowColor(),
    shadowOffset: Dp = enclaveButtonShadowOffset(),
    outlined: Boolean = false,
): Modifier {
    val resolvedIndication = indication ?: LocalIndication.current
    val resolvedInteractionSource = interactionSource ?: remember { MutableInteractionSource() }
    return enclaveSurface(
        backgroundColor = backgroundColor,
        borderColor = borderColor,
        withShadow = withShadow,
        shadowColor = shadowColor,
        shadowOffset = shadowOffset,
        shape = shape,
        outlined = outlined,
    ).clip(shape).clickable(
        interactionSource = resolvedInteractionSource,
        indication = resolvedIndication,
        enabled = enabled,
        onClick = onClick,
    )
}
