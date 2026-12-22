package com.browntowndev.enclave.domain.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * ENC-788 characterization pins for the PCM RMS / audio-level DSP extracted
 * from `LiveVoiceCoordinator` (feature/chat). Expected values are hand-computed
 * reference arithmetic (RMS = sqrt(mean(s^2)) / 32768 over signed 16-bit LE
 * samples), not readings copied from the production implementation.
 */
@Tag("characterization")
class PcmRmsAnalyzerTest {
    private val detector = BargeInDetector()

    private fun pcm16(vararg samples: Int): ByteArray {
        val frame = ByteArray(samples.size * 2)
        samples.forEachIndexed { index, sample ->
            frame[index * 2] = (sample and 0xFF).toByte()
            frame[index * 2 + 1] = ((sample shr 8) and 0xFF).toByte()
        }
        return frame
    }

    @Test
    @DisplayName("characterization: silent (all-zero) input has level 0")
    fun silentInputIsZero() {
        assertEquals(0f, PcmRms.level(pcm16(0, 0, 0, 0)), TOLERANCE)
    }

    @Test
    @DisplayName("characterization: empty frame has level 0")
    fun emptyFrameIsZero() {
        assertEquals(0f, PcmRms.level(ByteArray(0)), TOLERANCE)
    }

    @Test
    @DisplayName("characterization: single-byte frame has level 0 (no complete sample)")
    fun singleByteFrameIsZero() {
        assertEquals(0f, PcmRms.level(byteArrayOf(0x10)), TOLERANCE)
    }

    @Test
    @DisplayName("characterization: odd trailing byte is ignored, one half-scale sample is 0.5")
    fun oddTrailingByteIsIgnored() {
        val frame = byteArrayOf(0x00, 0x40, 0x7F) // sample 16384 plus a dangling byte

        assertEquals(0.5f, PcmRms.level(frame), TOLERANCE)
    }

    @Test
    @DisplayName("characterization: full-scale positive is 32767/32768, just under 1")
    fun fullScalePositive() {
        assertEquals(32767f / 32768f, PcmRms.level(pcm16(32767, 32767)), TOLERANCE)
    }

    @Test
    @DisplayName("characterization: full-scale negative (-32768) reaches exactly 1")
    fun fullScaleNegativeIsOne() {
        assertEquals(1f, PcmRms.level(pcm16(-32768, -32768)), TOLERANCE)
    }

    @Test
    @DisplayName("characterization: mixed signs 16384,-16384,0,8192 give RMS 0.375")
    fun mixedSignSamples() {
        // sqrt((16384^2 + 16384^2 + 0 + 8192^2) / 4) / 32768 = 12288 / 32768 = 0.375
        assertEquals(0.375f, PcmRms.level(pcm16(16384, -16384, 0, 8192)), TOLERANCE)
    }

    @Test
    @DisplayName("characterization: negative samples contribute by magnitude (sign-insensitive)")
    fun negativeSamplesUseMagnitude() {
        assertEquals(0.25f, PcmRms.level(pcm16(8192, -8192)), TOLERANCE)
    }

    @Test
    @DisplayName("characterization: arbitrary samples 1000,-2000,3000 match hand RMS")
    fun arbitrarySamples() {
        // sqrt((1000^2 + 2000^2 + 3000^2) / 3) / 32768
        val expected = (Math.sqrt((1000.0 * 1000 + 2000.0 * 2000 + 3000.0 * 3000) / 3) / 32768).toFloat()

        assertEquals(expected, PcmRms.level(pcm16(1000, -2000, 3000)), TOLERANCE)
    }

    @Test
    @DisplayName("characterization: levelRange only averages samples inside [startByte, endByte)")
    fun levelRangeSubrange() {
        val frame = pcm16(32767, 8192, 8192, 0)

        assertEquals(0.25f, PcmRms.levelRange(frame, 2, 6), TOLERANCE)
    }

    @Test
    @DisplayName("characterization: levelRange shorter than one sample is 0")
    fun levelRangeTooShortIsZero() {
        val frame = pcm16(8192, 8192)

        assertEquals(0f, PcmRms.levelRange(frame, 0, 1), TOLERANCE)
        assertEquals(0f, PcmRms.levelRange(frame, 3, 3), TOLERANCE)
    }

    @Test
    @DisplayName("characterization: windowLevels splits at 960 bytes and keeps a partial final window")
    fun windowLevelsSplitsFrames() {
        val frame = ByteArray(960 + 4) // loud window (all 16384) + partial quiet window (all 8192)

        for (index in 0 until 960 step 2) {
            frame[index] = 0x00
            frame[index + 1] = 0x40
        }
        for (index in 960 until frame.size step 2) {
            frame[index] = 0x00
            frame[index + 1] = 0x20
        }

        val levels = PcmRms.windowLevels(frame)

        assertEquals(2, levels.size)
        assertEquals(0.5f, levels[0], TOLERANCE)
        assertEquals(0.25f, levels[1], TOLERANCE)
    }

    @Test
    @DisplayName("characterization: windowLevels of an empty frame is empty")
    fun windowLevelsEmpty() {
        assertTrue(PcmRms.windowLevels(ByteArray(0)).isEmpty())
    }

    @Test
    @DisplayName("characterization: windowLevels drops a lone trailing byte")
    fun windowLevelsDropsLoneTrailingByte() {
        val frame = byteArrayOf(0x00, 0x40, 0x7F) // one full window of 3 bytes: 1 sample + dangling byte

        val levels = PcmRms.windowLevels(frame)

        assertEquals(listOf(0.5f), levels)
    }

    @Test
    @DisplayName("characterization: decayedLevel keeps 82 percent of the current level")
    fun decayedLevel() {
        assertEquals(0.41f, PcmRms.decayedLevel(0.5f), TOLERANCE)
        assertEquals(0f, PcmRms.decayedLevel(0f), TOLERANCE)
    }

    @Test
    @DisplayName("characterization: baseline EMA adopts 5 percent of each frame")
    fun baselineEma() {
        assertEquals(0.01f, detector.updateBaseline(0.2f), TOLERANCE)
        assertEquals(0.0195f, detector.updateBaseline(0.2f), TOLERANCE)
    }

    @Test
    @DisplayName("characterization: non-full-duplex threshold is the fixed 0.015")
    fun thresholdWithoutFullDuplex() {
        detector.baselineRms = 0.5f

        assertEquals(0.015f, detector.bargeInThreshold(useFullDuplexCapture = false), TOLERANCE)
    }

    @Test
    @DisplayName("characterization: full-duplex threshold floors at 0.012, below the fixed threshold")
    fun thresholdWithFullDuplexFloor() {
        detector.baselineRms = 0f

        assertEquals(0.012f, detector.bargeInThreshold(useFullDuplexCapture = true), TOLERANCE)
    }

    @Test
    @DisplayName("characterization: full-duplex threshold is baseline plus 0.01 margin above the floor")
    fun thresholdWithFullDuplexBaseline() {
        detector.baselineRms = 0.02f
        assertEquals(0.03f, detector.bargeInThreshold(useFullDuplexCapture = true), TOLERANCE)

        detector.baselineRms = 0.005f
        assertEquals(0.015f, detector.bargeInThreshold(useFullDuplexCapture = true), TOLERANCE)
    }

    @Test
    @DisplayName("characterization: barge-in fires on the third consecutive high-energy frame")
    fun bargeInAfterThreeConsecutiveLoudFrames() {
        assertFalse(detector.observeHighEnergy(micLevel = 0.2f, useFullDuplexCapture = false))
        assertFalse(detector.observeHighEnergy(micLevel = 0.2f, useFullDuplexCapture = false))
        assertTrue(detector.observeHighEnergy(micLevel = 0.2f, useFullDuplexCapture = false))
    }

    @Test
    @DisplayName("characterization: a quiet frame resets the consecutive high-energy count")
    fun quietFrameResetsCount() {
        detector.observeHighEnergy(micLevel = 0.2f, useFullDuplexCapture = false)
        detector.observeHighEnergy(micLevel = 0.2f, useFullDuplexCapture = false)

        assertFalse(detector.observeHighEnergy(micLevel = 0f, useFullDuplexCapture = false))
        assertFalse(detector.observeHighEnergy(micLevel = 0.2f, useFullDuplexCapture = false))
        assertFalse(detector.observeHighEnergy(micLevel = 0.2f, useFullDuplexCapture = false))
        assertTrue(detector.observeHighEnergy(micLevel = 0.2f, useFullDuplexCapture = false))
    }

    @Test
    @DisplayName("characterization: a frame exactly at threshold counts as high energy")
    fun thresholdFrameCounts() {
        assertFalse(detector.observeHighEnergy(micLevel = 0.015f, useFullDuplexCapture = false))
        assertFalse(detector.observeHighEnergy(micLevel = 0.015f, useFullDuplexCapture = false))
        assertTrue(detector.observeHighEnergy(micLevel = 0.015f, useFullDuplexCapture = false))
    }

    @Test
    @DisplayName("characterization: resetBargeInState clears baseline and count together")
    fun resetBargeInState() {
        detector.updateBaseline(0.2f)
        detector.observeHighEnergy(micLevel = 0.2f, useFullDuplexCapture = false)
        detector.observeHighEnergy(micLevel = 0.2f, useFullDuplexCapture = false)

        detector.resetBargeInState()

        assertEquals(0.012f, detector.bargeInThreshold(useFullDuplexCapture = true), TOLERANCE)
        assertFalse(detector.observeHighEnergy(micLevel = 0.2f, useFullDuplexCapture = false))
        assertFalse(detector.observeHighEnergy(micLevel = 0.2f, useFullDuplexCapture = false))
        assertTrue(detector.observeHighEnergy(micLevel = 0.2f, useFullDuplexCapture = false))
    }

    @Test
    @DisplayName("characterization: resetHighEnergyCount clears only the count, keeping the baseline")
    fun resetHighEnergyCountKeepsBaseline() {
        detector.updateBaseline(0.2f)
        detector.observeHighEnergy(micLevel = 0.2f, useFullDuplexCapture = false)
        detector.observeHighEnergy(micLevel = 0.2f, useFullDuplexCapture = false)

        detector.resetHighEnergyCount()

        assertEquals(0.01f, detector.baselineRms, TOLERANCE)
        assertFalse(detector.observeHighEnergy(micLevel = 0.2f, useFullDuplexCapture = false))
        assertFalse(detector.observeHighEnergy(micLevel = 0.2f, useFullDuplexCapture = false))
        assertTrue(detector.observeHighEnergy(micLevel = 0.2f, useFullDuplexCapture = false))
    }

    @Test
    @DisplayName("characterization: windowLevels of an exact 960-byte frame is one full window")
    fun windowLevelsExactWindow() {
        val frame = pcm16(*IntArray(480) { 16384 })

        assertEquals(listOf(0.5f), PcmRms.windowLevels(frame))
    }

    @Test
    @DisplayName("characterization: windowLevels drops a lone trailing byte in a second window")
    fun windowLevelsDropsLoneByteInSecondWindow() {
        // One full loud window (960 bytes) plus a single dangling byte: the
        // partial second window holds no complete sample and is dropped.
        val frame = ByteArray(961)

        for (index in 0 until 960 step 2) {
            frame[index] = 0x00
            frame[index + 1] = 0x40
        }

        assertEquals(listOf(0.5f), PcmRms.windowLevels(frame))
    }

    @Test
    @DisplayName("characterization: a frame exactly at the full-duplex threshold counts as high energy")
    fun fullDuplexThresholdFrameCounts() {
        detector.baselineRms = 0.02f // full-duplex threshold = 0.02 + 0.01 = 0.03

        assertFalse(detector.observeHighEnergy(micLevel = 0.03f, useFullDuplexCapture = true))
        assertFalse(detector.observeHighEnergy(micLevel = 0.03f, useFullDuplexCapture = true))
        assertTrue(detector.observeHighEnergy(micLevel = 0.03f, useFullDuplexCapture = true))
    }

    @Test
    @DisplayName("characterization: frames just below the fixed threshold never count as high energy")
    fun belowThresholdFramesDoNotCount() {
        assertFalse(detector.observeHighEnergy(micLevel = 0.0149f, useFullDuplexCapture = false))
        assertFalse(detector.observeHighEnergy(micLevel = 0.0149f, useFullDuplexCapture = false))
        assertFalse(detector.observeHighEnergy(micLevel = 0.0149f, useFullDuplexCapture = false))
    }

    private companion object {
        const val TOLERANCE = 1e-6f
    }
}
