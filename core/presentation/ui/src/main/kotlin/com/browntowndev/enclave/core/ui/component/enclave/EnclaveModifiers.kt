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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSimple
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.backgroundColor
import androidx.compose.ui.semantics.shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveColors
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassStyle
import com.browntowndev.enclave.core.ui.theme.EnclaveSurfacePolicy
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeSpec
import com.browntowndev.enclave.core.ui.theme.EnclaveNeoTokens
import com.browntowndev.enclave.core.ui.theme.GlassStyleResolver
import com.browntowndev.enclave.core.ui.theme.LocalEnclaveTheme
import com.browntowndev.enclave.core.ui.theme.rememberGlassHazeState
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.blur.hazeBlur
import kotlin.math.ceil
import kotlin.math.min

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

/**
 * Shared shape-outline cache for [EnclaveHardShadowNode] and
 * [EnclaveSurfaceNode] (ENC-1114 review F3): one invalidation policy for
 * both nodes — the outline is cached per (shape, size, layoutDirection),
 * and [invalidate] drops the entry so the next [outline] call re-creates
 * it under `observeReads`. [extraReads] runs inside the same
 * `observeReads` block as `createOutline`, so the node's single active
 * observation covers every read source; a second subscription would
 * replace the first (review F7).
 */
private class OutlineCache {
    private var cachedShape: Shape? = null
    private var cachedSize: Size = Size.Unspecified
    private var cachedLayoutDirection: LayoutDirection? = null
    private var cachedOutline: Outline? = null
    private var tmpOutline: Outline? = null

    fun invalidate() {
        cachedShape = null
        cachedSize = Size.Unspecified
        cachedLayoutDirection = null
        cachedOutline = null
    }

    fun <T> outline(
        node: T,
        density: Density,
        shape: Shape,
        size: Size,
        layoutDirection: LayoutDirection,
        extraReads: () -> Unit = {},
    ): Outline where T : Modifier.Node, T : ObserverModifierNode {
        val cached = cachedOutline
        val shapeMatches = cachedShape == shape
        val sizeMatches = cachedSize == size
        val layoutDirectionMatches = cachedLayoutDirection == layoutDirection
        val isCacheValid = shapeMatches && sizeMatches && layoutDirectionMatches
        if (cached != null && isCacheValid) {
            return cached
        }
        node.observeReads {
            extraReads()
            tmpOutline = shape.createOutline(size, layoutDirection, density)
        }
        val outline = requireNotNull(tmpOutline) { "createOutline must produce an outline" }
        tmpOutline = null
        cachedOutline = outline
        cachedShape = shape
        cachedSize = size
        cachedLayoutDirection = layoutDirection
        return outline
    }
}

private data class EnclaveHardShadowElement(
    private val offset: Dp,
    private val color: Color,
    private val shape: Shape,
) : ModifierNodeElement<EnclaveHardShadowNode>() {
    override fun create(): EnclaveHardShadowNode = EnclaveHardShadowNode(offset, color, shape)

    override fun update(node: EnclaveHardShadowNode) {
        node.offset = offset
        node.color = color
        node.shape = shape
        // update() fires only when this element is unequal to the previous
        // one (data-class equals), so invalidating here redraws exactly on
        // input change and never on equality (review F1). Node fields are
        // plain vars, not snapshot state: without this the node reuses the
        // stale shadow until an unrelated invalidation.
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "enclaveHardShadow"
    }
}

private class EnclaveHardShadowNode(
    var offset: Dp,
    var color: Color,
    var shape: Shape,
) : Modifier.Node(), DrawModifierNode, ObserverModifierNode {

    private val outlineCache = OutlineCache()
    private var cachedPath: Path? = null
    private var cachedPathOutline: Outline? = null

    override fun onObservedReadsChanged() {
        outlineCache.invalidate()
        cachedPath = null
        cachedPathOutline = null
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        val path = obtainPath()
        val offsetPx = offset.toPx()
        withTransform({ translate(left = offsetPx, top = offsetPx) }) {
            drawPath(path, color)
        }
        drawContent()
    }

    private fun ContentDrawScope.obtainPath(): Path {
        val outline =
            outlineCache.outline(
                node = this@EnclaveHardShadowNode,
                density = this,
                shape = shape,
                size = size,
                layoutDirection = layoutDirection,
            )
        val cached = cachedPath
        if (cached != null && cachedPathOutline === outline) {
            return cached
        }
        return Path().apply { addOutline(outline) }.also {
            cachedPath = it
            cachedPathOutline = outline
        }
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
 *
 * Pure (ENC-1114): takes the spec's [colors] explicitly so the Node
 * implementations can resolve inside their draw phase via
 * `currentValueOf(LocalEnclaveTheme)` instead of reading the theme in
 * composition. Logic is verbatim from the former composable version.
 */
private fun resolveSurfaceBorder(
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
    shape: Shape = EnclaveThemeAccessor.shapes.panel,
    indication: Indication? = null,
    interactionSource: MutableInteractionSource? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
    backgroundColor: Color,
    borderColor: Color?,
    withShadow: Boolean,
    shadowColor: Color? = null,
    shadowOffset: Dp? = null,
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

/**
 * Element for [enclaveSurface]/[enclaveMenuSurface] (ENC-1114). Menu mode
 * is the explicit [isMenuSurface] flag (the fill resolves to
 * `surfaceRaised` from it — review F4); null
 * [shadowColor]/[shadowOffset]/[shape] resolve from the active spec in
 * the draw phase.
 */
private data class EnclaveSurfaceElement(
    private val backgroundColor: Color?,
    private val borderColor: Color?,
    private val withShadow: Boolean,
    private val shadowColor: Color?,
    private val shadowOffset: Dp?,
    private val shape: Shape?,
    private val outlined: Boolean,
    private val isMenuSurface: Boolean,
) : ModifierNodeElement<EnclaveSurfaceNode>() {
    override fun create(): EnclaveSurfaceNode =
        EnclaveSurfaceNode(
            backgroundColor = backgroundColor,
            borderColor = borderColor,
            withShadow = withShadow,
            shadowColor = shadowColor,
            shadowOffset = shadowOffset,
            shape = shape,
            outlined = outlined,
            isMenuSurface = isMenuSurface,
        )

    override fun update(node: EnclaveSurfaceNode) {
        node.backgroundColor = backgroundColor
        node.borderColor = borderColor
        node.withShadow = withShadow
        node.shadowColor = shadowColor
        node.shadowOffset = shadowOffset
        node.shape = shape
        node.outlined = outlined
        node.isMenuSurface = isMenuSurface
        // update() fires only on element inequality (data-class equals),
        // so this invalidates exactly on input change — selection,
        // enabled, and animated-press corners reach the node here —
        // and never when equal (review F1). The outline cache keys on
        // (shape, size, layoutDirection) equality and the shadow path on
        // the outline instance, so they recompute only when the shape
        // actually changed.
        node.invalidateDraw()
        node.invalidateSemantics()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "enclaveSurface"
    }
}

private class EnclaveSurfaceNode(
    var backgroundColor: Color?,
    var borderColor: Color?,
    var withShadow: Boolean,
    var shadowColor: Color?,
    var shadowOffset: Dp?,
    var shape: Shape?,
    var outlined: Boolean,
    var isMenuSurface: Boolean,
) : Modifier.Node(),
    DrawModifierNode,
    CompositionLocalConsumerModifierNode,
    ObserverModifierNode,
    SemanticsModifierNode {

    override val isImportantForBounds: Boolean = false

    private val outlineCache = OutlineCache()
    private val borderRenderer = EnclaveBorderRenderer()
    private var lastShadowPath: Path? = null
    private var lastShadowOutline: Outline? = null

    override fun onAttach() {
        observeReads { currentValueOf(LocalEnclaveTheme) }
    }

    override fun onDetach() {
        borderRenderer.release(requireGraphicsContext())
    }

    override fun onObservedReadsChanged() {
        resetOutlineCache()
        invalidateDraw()
        invalidateSemantics()
        // Re-subscribe theme reads only; the cache reset above guarantees
        // the next draw misses in OutlineCache.outline, whose combined
        // theme+shape observeReads block then becomes the single active
        // observation again (review F7). Until that draw, the theme-only
        // subscription keeps theme changes observable.
        observeReads { currentValueOf(LocalEnclaveTheme) }
    }

    /** Resolved shape shared by [draw] and [applySemantics] (review F6). */
    private fun resolveShape(spec: EnclaveThemeSpec): Shape = shape ?: spec.shapes.panel

    /** Resolved fill shared by [draw] and [applySemantics] (review F6). */
    private fun resolveFillColor(spec: EnclaveThemeSpec): Color =
        if (isMenuSurface) {
            spec.colors.surfaceRaised
        } else {
            backgroundColor ?: spec.colors.surfaceRaised
        }

    override fun ContentDrawScope.draw() {
        val spec = currentValueOf(LocalEnclaveTheme)
        val resolvedShape = resolveShape(spec)
        val outline =
            outlineCache.outline(
                node = this@EnclaveSurfaceNode,
                density = this,
                shape = resolvedShape,
                size = size,
                layoutDirection = layoutDirection,
            ) {
                // Same observeReads block as the shape read inside
                // OutlineCache.outline: one active observation covers
                // theme and shape reads together (review F7).
                this@EnclaveSurfaceNode.currentValueOf(LocalEnclaveTheme)
            }
        // Draw order: shadow, shaped fill, content, border last — the
        // border paints over content edges, matching the shipped output
        // (screenshot goldens). Painting it under content changed pixels
        // at overlap spots (review F5 reverted on that evidence).
        if (withShadow && spec.elevations.useHardShadow) {
            val shadowPath = obtainShadowPath(outline)
            val offsetPx = (shadowOffset ?: spec.elevations.buttonShadowOffset).toPx()
            withTransform({ translate(left = offsetPx, top = offsetPx) }) {
                drawPath(shadowPath, shadowColor ?: spec.elevations.hardShadowColor)
            }
        }
        val fillColor = resolveFillColor(spec)
        if (resolvedShape === RectangleShape) {
            drawRect(fillColor)
        } else {
            drawOutline(outline, fillColor)
        }
        val border =
            resolveSurfaceBorder(
                policy = spec.surfacePolicy,
                colors = spec.colors,
                outlined = outlined,
                borderColor = borderColor,
            )
        drawContent()
        if (border != null) {
            with(borderRenderer) {
                drawBorder(
                    outline = outline,
                    width = border.width,
                    color = border.color,
                    graphicsContext = { this@EnclaveSurfaceNode.requireGraphicsContext() },
                )
            }
        }
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        val spec = currentValueOf(LocalEnclaveTheme)
        shape = resolveShape(spec)
        backgroundColor = ColorProducer { resolveFillColor(spec) }
    }

    private fun obtainShadowPath(outline: Outline): Path {
        val cached = lastShadowPath
        if (cached != null && lastShadowOutline === outline) {
            return cached
        }
        return Path().apply { addOutline(outline) }.also {
            lastShadowPath = it
            lastShadowOutline = outline
        }
    }

    private fun resetOutlineCache() {
        outlineCache.invalidate()
        lastShadowPath = null
        lastShadowOutline = null
        borderRenderer.resetCaches()
    }
}

/**
 * Solid-color border renderer owned by [EnclaveSurfaceNode] — the single
 * upgrade point for the vendored border logic (review F2): it replicates
 * foundation 1.13.1 `BorderLogic` (pinned in
 * `gradle/libs.versions.toml`); on a foundation bump, diff this class
 * against the new `BorderLogic` and re-port any upstream fix. The logic
 * lives here rather than in node delegates because a
 * `DelegatingModifierNode` cannot chain multiple draw delegates safely
 * in 1.13.1 (`LayoutNodeDrawScope.nextDrawNode` walks the owner spine
 * child, skipping sibling delegates while dispatch invokes each —
 * content would redraw per delegate).
 *
 * Owns the generic-mask and rounded-path caches plus the offscreen
 * layer lifecycle; [resetCaches] mirrors the node's former
 * `resetOutlineCache` border invalidation (mask/rounded keys only —
 * the reusable `Path` buffers intentionally survive).
 */
private class EnclaveBorderRenderer {
    private var borderLayer: GraphicsLayer? = null
    private var genericMaskPath: Path? = null
    private var genericMaskOutline: Outline.Generic? = null
    private var roundedBorderPath: Path? = null
    private var roundedBorderInsetPath: Path? = null
    private var lastRoundedRect: RoundRect? = null
    private var lastRoundedStrokeWidth: Float = Float.NaN

    fun resetCaches() {
        genericMaskOutline = null
        lastRoundedRect = null
        lastRoundedStrokeWidth = Float.NaN
    }

    fun release(graphicsContext: GraphicsContext) {
        borderLayer?.let {
            graphicsContext.releaseGraphicsLayer(it)
            borderLayer = null
        }
    }

    /**
     * Solid-color border replicating foundation 1.13.1 `BorderLogic`
     * (bounds = outline bounds, the default fix flag): width is ceiled,
     * stroke clamped to half the smaller bound, fill-area fallback when
     * the stroke consumes the shape.
     */
    fun ContentDrawScope.drawBorder(
        outline: Outline,
        width: Dp,
        color: Color,
        graphicsContext: () -> GraphicsContext,
    ) {
        val widthPx =
            when (width) {
                Dp.Hairline -> 1f
                Dp.Unspecified -> 0f
                else -> ceil(width.toPx())
            }
        if (widthPx <= 0f) return
        val bounds = outline.bounds
        if (bounds.isEmpty) return
        when (outline) {
            is Outline.Generic -> drawGenericBorder(outline, widthPx, color, graphicsContext)
            is Outline.Rounded -> drawRoundedBorder(outline, widthPx, color, bounds)
            is Outline.Rectangle -> drawRectangleBorder(widthPx, color, bounds)
        }
    }

    private fun strokeWidthPx(widthPx: Float, bounds: Rect): Float =
        min(ceil(widthPx.coerceAtLeast(0f)), ceil(bounds.minDimension / 2)).coerceAtLeast(0f)

    private fun fillArea(strokeWidth: Float, bounds: Rect): Boolean =
        (strokeWidth * 2) > bounds.minDimension

    private fun borderTopLeft(strokeWidth: Float, bounds: Rect): Offset {
        val halfStroke = strokeWidth / 2
        return Offset(bounds.left + halfStroke, bounds.top + halfStroke)
    }

    private fun borderSize(strokeWidth: Float, bounds: Rect): Size =
        Size(bounds.width - strokeWidth, bounds.height - strokeWidth)

    private fun ContentDrawScope.drawRectangleBorder(widthPx: Float, color: Color, bounds: Rect) {
        val stroke = strokeWidthPx(widthPx, bounds)
        val fill = fillArea(stroke, bounds)
        drawRect(
            color = color,
            topLeft = if (fill) bounds.topLeft else borderTopLeft(stroke, bounds),
            size = if (fill) bounds.size else borderSize(stroke, bounds),
            style = if (fill) Fill else Stroke(stroke),
        )
    }

    private fun ContentDrawScope.drawRoundedBorder(
        outline: Outline.Rounded,
        widthPx: Float,
        color: Color,
        bounds: Rect,
    ) {
        val roundRect = outline.roundRect
        if (roundRect.isSimple) {
            drawSimpleRoundedBorder(roundRect = roundRect, widthPx = widthPx, color = color, bounds = bounds)
        } else {
            drawNonSimpleRoundedBorder(roundRect = roundRect, widthPx = widthPx, color = color, bounds = bounds)
        }
    }

    private fun ContentDrawScope.drawSimpleRoundedBorder(
        roundRect: RoundRect,
        widthPx: Float,
        color: Color,
        bounds: Rect,
    ) {
        val stroke = strokeWidthPx(widthPx, bounds)
        val cornerRadius = roundRect.topLeftCornerRadius
        val halfStroke = stroke / 2
        when {
            fillArea(stroke, bounds) -> {
                drawRoundRect(
                    color = color,
                    topLeft = bounds.topLeft,
                    size = bounds.size,
                    cornerRadius = cornerRadius,
                )
            }
            cornerRadius.x < halfStroke -> {
                clipRect(
                    bounds.left + stroke,
                    bounds.top + stroke,
                    bounds.right - stroke,
                    bounds.bottom - stroke,
                    clipOp = ClipOp.Difference,
                ) {
                    drawRoundRect(
                        color = color,
                        topLeft = bounds.topLeft,
                        size = bounds.size,
                        cornerRadius = cornerRadius,
                    )
                }
            }
            else -> {
                drawRoundRect(
                    color = color,
                    topLeft = borderTopLeft(stroke, bounds),
                    size = borderSize(stroke, bounds),
                    cornerRadius = cornerRadius.shrunk(halfStroke),
                    style = Stroke(stroke),
                )
            }
        }
    }

    private fun CornerRadius.shrunk(value: Float): CornerRadius =
        CornerRadius(maxOf(0f, x - value), maxOf(0f, y - value))

    private fun ContentDrawScope.drawNonSimpleRoundedBorder(
        roundRect: RoundRect,
        widthPx: Float,
        color: Color,
        bounds: Rect,
    ) {
        val stroke = strokeWidthPx(widthPx, bounds)
        if (lastRoundedRect != roundRect || lastRoundedStrokeWidth != stroke) {
            val fill = fillArea(stroke, bounds)
            val path = (roundedBorderPath ?: Path().also { roundedBorderPath = it }).apply {
                reset()
                addRoundRect(roundRect)
                if (!fill) {
                    val insetPath =
                        (roundedBorderInsetPath ?: Path().also { roundedBorderInsetPath = it }).apply {
                            reset()
                            addRoundRect(
                                RoundRect(
                                    left = roundRect.left + stroke,
                                    top = roundRect.top + stroke,
                                    right = roundRect.right - stroke,
                                    bottom = roundRect.bottom - stroke,
                                    topLeftCornerRadius = roundRect.topLeftCornerRadius.shrunk(stroke),
                                    topRightCornerRadius = roundRect.topRightCornerRadius.shrunk(stroke),
                                    bottomLeftCornerRadius = roundRect.bottomLeftCornerRadius.shrunk(stroke),
                                    bottomRightCornerRadius = roundRect.bottomRightCornerRadius.shrunk(stroke),
                                ),
                            )
                        }
                    op(this, insetPath, PathOperation.Difference)
                }
            }
            lastRoundedRect = roundRect
            lastRoundedStrokeWidth = stroke
            roundedBorderPath = path
        }
        drawPath(requireNotNull(roundedBorderPath) { "Rounded border path missing" }, color)
    }

    private fun ContentDrawScope.drawGenericBorder(
        outline: Outline.Generic,
        widthPx: Float,
        color: Color,
        graphicsContext: () -> GraphicsContext,
    ) {
        val pathBounds = outline.path.getBounds()
        if (pathBounds.isEmpty) return
        val stroke = strokeWidthPx(widthPx, pathBounds)
        if (fillArea(stroke, pathBounds)) {
            drawPath(outline.path, color)
            return
        }
        val maskPath =
            if (genericMaskOutline === outline) {
                requireNotNull(genericMaskPath) { "Generic mask path missing" }
            } else {
                Path().apply {
                    addRect(pathBounds)
                    op(this, outline.path, PathOperation.Difference)
                }.also {
                    genericMaskPath = it
                    genericMaskOutline = outline
                }
            }
        val pathBoundsSize =
            IntSize(ceil(pathBounds.width).toInt(), ceil(pathBounds.height).toInt())
        val layer =
            borderLayer
                ?: graphicsContext().createGraphicsLayer().also { borderLayer = it }
        layer.compositingStrategy = CompositingStrategy.Offscreen
        translate(pathBounds.left, pathBounds.top) {
            layer.record(pathBoundsSize) {
                translate(-pathBounds.left, -pathBounds.top) {
                    drawPath(outline.path, color, style = Stroke(stroke * 2))
                    scale((size.width + 1) / size.width, (size.height + 1) / size.height) {
                        drawPath(maskPath, color, blendMode = BlendMode.Clear)
                    }
                }
            }
            drawLayer(layer)
        }
    }
}

