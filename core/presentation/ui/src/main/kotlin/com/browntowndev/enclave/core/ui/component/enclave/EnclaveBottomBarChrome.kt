package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.core.ui.theme.rememberGlassHazeState

/**
 * Bottom app bar chrome (ENC-1167): the single shared bottom-bar shell,
 * mirroring [EnclaveAppBarChrome] at the bottom edge — glass blur over the
 * haze source via [enclaveGlassEffect] with the `glass.bottomBar` role,
 * solid [color] otherwise, top hairline, and content padded above the
 * navigation bar. Callers must not hand-roll this recipe.
 *
 * Padding composes as: hairline, then [verticalPadding] above the content,
 * then the content, then [verticalPadding] below it, then the navigation-bar
 * inset (bottom only, via `navigationBarsPadding`). The equal top/bottom
 * [verticalPadding] (default [ShippopotamusSpacing.s16]) centers a lone
 * button in its bar. [horizontalPadding] defaults to the screen margin so
 * bar content aligns with screen content; pass an explicit value to match a
 * screen's own inset instead.
 *
 * Unlike the top chrome, this bar does not restyle system bars: the top
 * chrome already owns the status-bar appearance, and the navigation-bar
 * appearance is not this bar's to paint.
 *
 * Hosted through `EnclaveTabScaffold(overlayBottomBar = true)` the bar
 * glazes over content scrolling beneath it; without a glass host it renders
 * solid in-flow and the scaffold pads the content column instead — either
 * way the bar owns its insets, so content must not add its own.
 *
 * Opt-in variants (ENC-1220, defaults preserve the behavior above for the
 * configure scaffold and DownloadControls): [contentColor] overrides the
 * Surface content color ([Color.Unspecified] keeps the matching color for
 * the resolved bar color); [showHairline] = false drops the top hairline;
 * [useSafeDrawingBottomInset] pads the bottom safe-drawing inset (IME and
 * cutout included) instead of navigation bars only, for the keyboard-lift
 * path the input dock relies on; [shape] hosts a shaped dock: the glass
 * effect moves onto a clipped inner box (solid mode draws
 * [enclaveSurface] with the spec border in [shape] instead), so the
 * rounded corners reveal the haze source exactly as the former
 * hand-rolled input-bar recipe did. In shaped mode the inner box wraps
 * the inset and padding, so glass still covers those strips.
 */
// ENC-943 (LongParameterList, 9 params): Compose hoisting: parameters are this composable's chrome variant surface.; grouping rejected: a holder would scatter the variant surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun EnclaveBottomBarChrome(
    color: Color = EnclaveThemeAccessor.colors.surfaceRaised,
    contentColor: Color = Color.Unspecified,
    horizontalPadding: Dp = EnclaveThemeAccessor.screenHorizontalPadding,
    verticalPadding: Dp = ShippopotamusSpacing.s16,
    shape: Shape? = null,
    showHairline: Boolean = true,
    useSafeDrawingBottomInset: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val glass = EnclaveThemeAccessor.glass
    val barColor = enclaveGlassBarColor(color)
    val resolvedContentColor =
        if (contentColor == Color.Unspecified) contentColorFor(barColor) else contentColor
    // Shaped variant (ENC-1220): glass/solid draws on a clipped inner box
    // wrapping the inset and padding columns below, matching the former
    // UniversalInputBar inner box. Unshaped bars keep the glass effect on
    // the Surface modifier exactly as before.
    val shapedBoxModifier =
        if (shape != null) enclaveBottomBarShapedModifier(shape = shape, color = color) else Modifier
    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .then(if (shape == null) Modifier.enclaveGlassEffect(glass.bottomBar) else Modifier),
        color = barColor,
        contentColor = resolvedContentColor,
    ) {
        Box(modifier = Modifier.fillMaxWidth().then(shapedBoxModifier)) {
            Column {
                if (showHairline) {
                    // Permanent glazed-bar hairline from the spec bundle (ENC-138),
                    // mirrored from the top chrome.
                    HorizontalDivider(
                        thickness = glass.hairlineWidth,
                        color = glass.hairlineColor,
                    )
                }
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .enclaveBottomBarInset(useSafeDrawingBottomInset)
                            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
                    content = content,
                )
            }
        }
    }
}

/** Bottom-inset variant: navigation bars only, or safe-drawing (IME/cutout) for the input dock. */
@Composable
private fun Modifier.enclaveBottomBarInset(useSafeDrawingBottomInset: Boolean): Modifier =
    if (useSafeDrawingBottomInset) {
        windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
    } else {
        navigationBarsPadding()
    }

/**
 * Shaped-dock face (ENC-1220): clipped to [shape]; glass under an active
 * host, otherwise the solid spec surface face in [color] with the spec border.
 */
@Composable
private fun enclaveBottomBarShapedModifier(
    shape: Shape,
    color: Color,
): Modifier =
    Modifier
        .clip(shape)
        .then(
            if (rememberGlassHazeState() != null) {
                Modifier.enclaveGlassEffect(EnclaveThemeAccessor.glass.bottomBar)
            } else {
                Modifier.enclaveSurface(
                    backgroundColor = color,
                    borderColor = enclaveBorderColor(),
                    withShadow = false,
                    shape = shape,
                )
            },
        )
