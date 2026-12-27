package com.browntowndev.enclave.feature.chat.components.toolcalls

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Terminal
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusPalette
import com.browntowndev.enclave.core.ui.theme.ShippopotamusPaletteLight
import com.browntowndev.enclave.feature.chat.ToolIconUi
import com.browntowndev.enclave.feature.chat.ToolTintUi

/** Platform glyph for one tool-card icon slot (ENC-1197). */
@Composable
internal fun toolIconVector(icon: ToolIconUi): ImageVector =
    when (icon) {
        ToolIconUi.SEARCH -> Icons.Filled.Search
        ToolIconUi.GLOBE -> Icons.Filled.Language
        ToolIconUi.ALTERNATE_EMAIL -> Icons.Filled.AlternateEmail
        ToolIconUi.TERMINAL -> Icons.Filled.Terminal
        ToolIconUi.DESCRIPTION -> Icons.Filled.Description
        ToolIconUi.HISTORY -> Icons.Filled.History
        ToolIconUi.IMAGE -> Icons.Filled.Image
        ToolIconUi.MOVIE -> Icons.Filled.Movie
        ToolIconUi.MUSIC_NOTE -> Icons.Filled.MusicNote
        ToolIconUi.IMAGE_SEARCH -> Icons.Filled.ImageSearch
        ToolIconUi.LINK -> Icons.Filled.Link
        ToolIconUi.EXTENSION -> Icons.Filled.Extension
        ToolIconUi.BUILD -> Icons.Filled.Build
    }

/** Full-strength category tint for one tool-card tint slot (ENC-1197). */
@Composable
internal fun toolTintColor(tint: ToolTintUi): Color {
    val spec = EnclaveThemeAccessor.spec
    val colors = spec.colors
    return when (tint) {
        ToolTintUi.INDIGO -> colors.accent
        ToolTintUi.SKY -> if (spec.dark) ShippopotamusPalette.Info else ShippopotamusPaletteLight.Info
        ToolTintUi.TEAL -> if (spec.dark) ShippopotamusPalette.Teal else ShippopotamusPaletteLight.Teal
        ToolTintUi.GREEN -> colors.success
        ToolTintUi.AMBER -> colors.warning
        ToolTintUi.VIOLET -> if (spec.dark) ShippopotamusPalette.Violet else ShippopotamusPaletteLight.Violet
        ToolTintUi.ROSE -> if (spec.dark) ShippopotamusPalette.Rose else ShippopotamusPaletteLight.Rose
        ToolTintUi.SLATE -> colors.textMuted
    }
}
