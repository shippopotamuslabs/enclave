package com.browntowndev.enclave.feature.chat.components

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.browntowndev.enclave.feature.chat.ResponseHapticPhase

private val GENERATING_BUZZ_TIMINGS_MS = longArrayOf(0L, 12L, 48L, 14L, 70L)
private val GENERATING_BUZZ_AMPLITUDES = intArrayOf(0, 70, 0, 85, 0)

interface StreamingResponseHapticController {
    fun startGeneratingBuzz()

    fun stop()
}

@Composable
fun StreamingResponseHapticEffect(
    hapticsEnabled: Boolean,
    phase: ResponseHapticPhase,
    controller: StreamingResponseHapticController = rememberStreamingResponseHapticController(),
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var isForeground by remember {
        mutableStateOf(
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED),
        )
    }

    DisposableEffect(lifecycleOwner, controller) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> isForeground = true
                    Lifecycle.Event.ON_STOP -> {
                        isForeground = false
                        controller.stop()
                    }
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller.stop()
        }
    }

    // The started guard ensures exactly one buzz plays per GeneratingBuzz
    // entry. It is tied to the controller: a controller swap starts a fresh
    // guard, so the new controller may buzz for the ongoing phase.
    val buzzGuard = remember(controller) { HapticBuzzGuard(previousHapticsEnabled = hapticsEnabled) }
    LaunchedEffect(hapticsEnabled, phase, controller, isForeground) {
        applyStreamingHapticPhase(
            hapticsEnabled = hapticsEnabled,
            isForeground = isForeground,
            phase = phase,
            controller = controller,
            guard = buzzGuard,
        )
    }
}

/** Per-controller buzz guard: whether the buzz already played, and the last seen enabled flag. */
private class HapticBuzzGuard(
    var buzzStarted: Boolean = false,
    var previousHapticsEnabled: Boolean,
)

private fun applyStreamingHapticPhase(
    hapticsEnabled: Boolean,
    isForeground: Boolean,
    phase: ResponseHapticPhase,
    controller: StreamingResponseHapticController,
    guard: HapticBuzzGuard,
) {
    if (!hapticsEnabled) {
        // Toggling haptics off mid-generation re-arms the guard, so toggling
        // back on buzzes again. Backgrounding does not reset: returning to
        // the foreground must not replay the buzz.
        if (guard.previousHapticsEnabled) guard.buzzStarted = false
        controller.stop()
    } else if (!isForeground) {
        controller.stop()
    } else {
        when (phase) {
            // Thinking never vibrates; stop only so a prior buzz cannot linger.
            ResponseHapticPhase.ThinkingPulse, ResponseHapticPhase.None -> {
                controller.stop()
                guard.buzzStarted = false
            }
            ResponseHapticPhase.GeneratingBuzz -> {
                if (!guard.buzzStarted) {
                    controller.startGeneratingBuzz()
                    guard.buzzStarted = true
                }
            }
        }
    }
    guard.previousHapticsEnabled = hapticsEnabled
}

@Composable
private fun rememberStreamingResponseHapticController(): StreamingResponseHapticController {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        AndroidStreamingResponseHapticController(context)
    }
}

private class AndroidStreamingResponseHapticController(
    context: Context,
) : StreamingResponseHapticController {
    private val vibrator: Vibrator =
        context.getSystemService(VibratorManager::class.java).defaultVibrator
    private var activePattern: ResponseHapticPhase = ResponseHapticPhase.None

    override fun startGeneratingBuzz() {
        startPattern(
            phase = ResponseHapticPhase.GeneratingBuzz,
            timings = GENERATING_BUZZ_TIMINGS_MS,
            amplitudes = GENERATING_BUZZ_AMPLITUDES,
        )
    }

    override fun stop() {
        if (activePattern == ResponseHapticPhase.None) return
        vibrator.cancel()
        activePattern = ResponseHapticPhase.None
    }

    private fun startPattern(
        phase: ResponseHapticPhase,
        timings: LongArray,
        amplitudes: IntArray,
    ) {
        if (activePattern == phase) return
        activePattern = phase
        // One-shot: repeat index -1 plays the waveform exactly once.
        vibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, REPEAT_NONE))
    }

    private companion object {
        private const val REPEAT_NONE = -1
    }
}
