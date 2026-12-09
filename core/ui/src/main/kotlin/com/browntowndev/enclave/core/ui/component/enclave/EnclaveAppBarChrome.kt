package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveNeoTokens
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.rememberGlassHazeState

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
    val hazeState = rememberGlassHazeState()
    val glassEnabled = hazeState != null
    EnclaveSystemBarStyle(color = color)
    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .enclaveGlassEffect(glass.topBar),
        color = if (glassEnabled) Color.Transparent else color,
    ) {
        Column {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(
                            horizontal = EnclaveNeoTokens.screenHorizontalPadding,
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
