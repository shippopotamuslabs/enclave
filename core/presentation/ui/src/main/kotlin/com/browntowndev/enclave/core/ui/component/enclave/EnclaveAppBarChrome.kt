package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/**
 * Top app bar chrome: extends [color] behind the status bar, pads content below it, bottom rule.
 * When the shared glass gate is active (see [rememberGlassHazeState]), the bar renders as a
 * translucent blur over the haze source instead of a solid [color] surface.
 */
@Composable
fun EnclaveAppBarChrome(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surface,
    content: @Composable RowScope.() -> Unit,
) {
    val glass = EnclaveThemeAccessor.glass
    EnclaveSystemBarStyle(color = color)
    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .enclaveGlassEffect(glass.topBar),
        color = enclaveGlassBarColor(color),
    ) {
        Column {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(
                            horizontal = EnclaveThemeAccessor.screenHorizontalPadding,
                            vertical = 8.dp,
                        ),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                content = content,
            )
            // Permanent glazed-bar hairline from the spec bundle (ENC-138):
            // Tonal 1.dp borderSubtle@40%, Neo neo width/borderStrong.
            HorizontalDivider(
                thickness = glass.hairlineWidth,
                color = glass.hairlineColor,
            )
        }
    }
}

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
 */
@Composable
fun EnclaveBottomBarChrome(
    modifier: Modifier = Modifier,
    color: Color = EnclaveThemeAccessor.colors.surfaceRaised,
    horizontalPadding: Dp = EnclaveThemeAccessor.screenHorizontalPadding,
    verticalPadding: Dp = ShippopotamusSpacing.s16,
    content: @Composable ColumnScope.() -> Unit,
) {
    val glass = EnclaveThemeAccessor.glass
    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .enclaveGlassEffect(glass.bottomBar),
        color = enclaveGlassBarColor(color),
    ) {
        Column {
            // Permanent glazed-bar hairline from the spec bundle (ENC-138),
            // mirrored from the top chrome.
            HorizontalDivider(
                thickness = glass.hairlineWidth,
                color = glass.hairlineColor,
            )
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = horizontalPadding, vertical = verticalPadding),
                content = content,
            )
        }
    }
}
