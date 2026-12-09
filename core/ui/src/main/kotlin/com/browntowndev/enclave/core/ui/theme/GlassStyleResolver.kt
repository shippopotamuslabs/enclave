package com.browntowndev.enclave.core.ui.theme

import androidx.compose.ui.graphics.Color
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect

/**
 * The single Haze style construction site (ENC-138): resolves one spec
 * [EnclaveGlassStyle] role value to a Haze 2.x blur style, mirroring
 * [ColorSchemeResolver]. Composables never build styles inline; they pass
 * a role style from `EnclaveThemeAccessor.glass` to the glass modifier.
 *
 * Haze 2.0.1 API note: the artifact ships `hazeBlur` + `HazeBlurStyle`
 * builder (no `hazeChild`/`HazeStyle`/`Thick` — see PR body). The spec
 * tint becomes a SrcOver color effect over the blurred source, with the
 * same tint as the fallback effect for platforms without real blur.
 */
object GlassStyleResolver {
    fun resolve(style: EnclaveGlassStyle): HazeBlurStyle =
        HazeBlurStyle {
            blurEnabled(true)
            blurRadius(style.blurRadius)
            noiseFactor(style.noiseFactor)
            backgroundColor(Color.Transparent)
            colorEffects(listOf(HazeColorEffect.tint(style.tint)))
            fallbackColorEffect(HazeColorEffect.tint(style.tint))
        }

    fun topBar(spec: EnclaveThemeSpec): HazeBlurStyle = resolve(spec.glass.topBar)

    fun bottomBar(spec: EnclaveThemeSpec): HazeBlurStyle = resolve(spec.glass.bottomBar)

    fun sheet(spec: EnclaveThemeSpec): HazeBlurStyle = resolve(spec.glass.sheet)
}
