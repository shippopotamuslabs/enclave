package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/**
 * Spec-shaped surface (replaces Material [androidx.compose.material3.Surface]).
 * Background, border policy, and corner geometry come from the active theme
 * spec via [Modifier.enclaveSurface] (ENC-39): borderless filled under Tonal
 * unless [outlined], always bordered under Neo. A null [borderColor] resolves
 * from the spec policy (`borderStrong` under Neo, `borderSubtle` for the
 * Tonal outlined variant). [EnclavePanel] is the column-oriented grouped variant.
 */
// ENC-943 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun EnclaveSurface(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surface,
    shape: Shape = EnclaveThemeAccessor.shapes.panel,
    borderColor: Color? = null,
    withShadow: Boolean = false,
    outlined: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier =
            modifier.enclaveSurface(
                backgroundColor = color,
                borderColor = borderColor,
                withShadow = withShadow,
                shape = shape,
                outlined = outlined,
            ),
        content = content,
    )
}

@Preview(showBackground = true)
@Composable
private fun EnclaveSurfaceTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveSurface { }
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveSurfaceTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveSurface { }
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveSurfaceNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveSurface { }
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveSurfaceNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveSurface { }
    }
}
