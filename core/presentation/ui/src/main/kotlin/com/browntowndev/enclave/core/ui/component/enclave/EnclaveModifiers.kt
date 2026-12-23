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
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.semantics.backgroundColor
import androidx.compose.ui.semantics.shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveColors
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassStyle
import com.browntowndev.enclave.core.ui.theme.EnclaveSurfacePolicy
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveNeoTokens
import com.browntowndev.enclave.core.ui.theme.GlassStyleResolver
import com.browntowndev.enclave.core.ui.theme.LocalEnclaveTheme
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
 *
 * Node-backed (ENC-1114): value-equal element (the former `drawWithCache`
 * lambda identity invalidated its cache every recomposition); identical
 * translated outline path, cached per size/layoutDirection/shape.
 */
fun Modifier.enclaveHardShadow(
    offset: Dp = EnclaveNeoTokens.buttonShadowOffsetLight,
    color: Color,
    shape: Shape = EnclaveNeoTokens.shape,
): Modifier = this.then(EnclaveHardShadowElement(offset, color, shape))

fun Modifier.enclaveBorder(
    width: Dp = EnclaveNeoTokens.borderWidth,
    color: Color,
    shape: Shape = EnclaveNeoTokens.shape,
): Modifier = border(width, color, shape)

internal data class ResolvedBorder(
    val width: Dp,
    val color: Color,
)

/**
 * Single border-policy resolution site for [enclaveSurface] and
 * [enclaveSurfaceEdges] (ENC-39 Chomp round 1): returns null when nothing
 * should be drawn (Tonal default), else the resolved (width, color).
 * Explicit [borderColor] and explicit [explicitBorderWidth] win; the
 * 0.dp-default sentinel picks `borderSubtle`, otherwise `borderStrong`.
 *
 * Pure (ENC-1114): takes the spec's [colors] explicitly so the Node
 * implementations can resolve inside their draw phase via
 * `currentValueOf(LocalEnclaveTheme)` instead of reading the theme in
 * composition. Logic is verbatim from the former composable version.
 */
internal fun resolveSurfaceBorder(
    policy: EnclaveSurfacePolicy,
    colors: EnclaveColors,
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
                colors.borderSubtle
            } else {
                colors.borderStrong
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
 *
 * Node-backed (ENC-1114): null [shadowColor]/[shadowOffset]/[shape]
 * are the only nullable inputs, and each means exactly one thing —
 * resolve from the active spec in the draw phase (same values the
 * former composable defaults read). Identical draw order/primitives
 * to the former modifier chain: shadow path, shaped fill, content,
 * border last — the border paints over content edges, matching the
 * shipped output pinned by the screenshot goldens (review F5). The
 * border replicates foundation 1.13.1 `BorderLogic` for a solid color
 * in [EnclaveBorderRenderer] (a delegating node cannot chain multiple
 * draw delegates safely).
 */
fun Modifier.enclaveSurface(
    backgroundColor: Color,
    borderColor: Color? = null,
    withShadow: Boolean = false,
    shadowColor: Color? = null,
    shadowOffset: Dp? = null,
    shape: Shape? = null,
    outlined: Boolean = false,
): Modifier =
    this.then(
        EnclaveSurfaceElement(
            backgroundColor = backgroundColor,
            borderColor = borderColor,
            withShadow = withShadow,
            shadowColor = shadowColor,
            shadowOffset = shadowOffset,
            shape = shape,
            outlined = outlined,
            isMenuSurface = false,
        ),
    )

/**
 * Canonical dropdown-menu surface (ENC-444): panel shape on
 * `surfaceRaised` with the spec border and the family elevation treatment
 * (hard shadow under Neo, none under Tonal — `enclaveSurface` resolves
 * both from the spec policy). Single owner for the menu chrome every
 * `DropdownMenu` in the app must use.
 *
 * Menu mode is the element's explicit `isMenuSurface` flag (review F4):
 * the node resolves the fill to `surfaceRaised` from the flag, not from
 * a null color. A null borderColor resolves exactly as the former
 * explicit `borderStrong` did (borderless Tonal default draws nothing;
 * otherwise the non-borderless fallback is `borderStrong`).
 */
fun Modifier.enclaveMenuSurface(): Modifier =
    this.then(
        EnclaveSurfaceElement(
            backgroundColor = null,
            borderColor = null,
            withShadow = true,
            shadowColor = null,
            shadowOffset = null,
            shape = null,
            outlined = false,
            isMenuSurface = true,
        ),
    )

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
