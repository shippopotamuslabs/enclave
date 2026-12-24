package com.browntowndev.enclave.core.ui.theme

import androidx.compose.ui.graphics.Color
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect

/**
 * The single Haze style construction site (ENC-138): resolves one spec
 * [EnclaveGlassStyle] role value to a Haze blur style, mirroring
 * [ColorSchemeResolver]. Composables never build styles inline; they pass
 * a role style from `EnclaveThemeAccessor.glass` to the glass modifier.
 *
 * Haze 2.2.0 note (ENC-622): the artifact ships `hazeBlur` + the opaque,
 * replayable `HazeBlurStyle` leaf (no `hazeChild`/`HazeStyle`/`Thick`).
 * A leaf compares by identity and its block runs only when a node resolves
 * the style, so callers must hoist the result (`remember(style)` in
 * `enclaveGlassEffect`) rather than rebuilding it per composition. The
 * spec tint becomes a SrcOver color effect over the blurred source, with
 * the same tint as `fallbackColorEffect`: on the unblurred (scrim) path
 * Haze 2.2 draws the fallback effect ahead of any boosted first color
 * effect, so the fallback bar keeps the spec tint at its authored alpha.
 * The RenderScript path presents nothing until its async capture
 * completes; `enclaveGlassEffect` covers that window with the same spec
 * tint as an underlay beneath the blur node. Noise is a Blur effect
 * only; the Glass API has no noise equivalent.
 *
 * `backgroundColor(Color.Transparent)` is intentional: fullscreen media
 * backdrops differ from `surfaceBase`. Callers that host glazed bars via
 * `EnclaveTabScaffold` must paint an opaque backdrop inside `hazeSource`
 * so blurred content stays at `alpha = 1.0` and cannot leak unblurred
 * pixels beneath the bar (ENC-1054).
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
}
