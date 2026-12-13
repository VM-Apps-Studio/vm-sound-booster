package com.kaushal.vmsoundbooster

import com.kaushal.vmsoundbooster.audio.BalanceMode
import com.kaushal.vmsoundbooster.audio.BoostMath
import com.kaushal.vmsoundbooster.audio.OutputDevices
import com.kaushal.vmsoundbooster.audio.OutputType
import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoostMathTest {
    @Test fun gainScale() {
        assertEquals(0, BoostMath.gainMb(0))
        assertEquals(480, BoostMath.gainMb(40))     // 40% = +4.8 dB
        assertEquals(1200, BoostMath.gainMb(100))
        assertEquals(0, BoostMath.gainMb(-5))
    }

    @Test fun clampToSafetyLimit() {
        assertEquals(100, BoostMath.clampPercent(150, 100))
        assertEquals(0, BoostMath.clampPercent(-3, 100))
        assertEquals(150, BoostMath.clampPercent(150, 150))
        assertEquals(100, BoostMath.normalizeSafetyLimit(123))
        assertEquals(200, BoostMath.normalizeSafetyLimit(200))
    }

    @Test fun highWarning() {
        assertTrue(BoostMath.needsHighWarning(71, accepted = false))
        assertFalse(BoostMath.needsHighWarning(70, accepted = false))
        assertFalse(BoostMath.needsHighWarning(95, accepted = true))
    }

    @Test fun stepNeverCrossesHighMarkWithoutConfirmation() {
        assertEquals(70, BoostMath.step(68, 5, 100, highAccepted = false))
        assertEquals(73, BoostMath.step(68, 5, 100, highAccepted = true))
        assertEquals(100, BoostMath.step(98, 5, 100, highAccepted = true))
        assertEquals(0, BoostMath.step(3, -5, 100, highAccepted = false))
    }

    @Test fun rampIsSmoothAndEndsOnTarget() {
        val r = BoostMath.ramp(0, 1000)
        assertEquals(BoostMath.RAMP_STEPS, r.size)
        assertEquals(1000, r.last())
        assertTrue(r.zipWithNext().all { (a, b) -> b - a in 0..150 })
        assertEquals(listOf(500), BoostMath.ramp(500, 500))
    }

    @Test fun splitGainKeepsTotalAndBalancedCompressesLessThanStrong() {
        BalanceMode.entries.forEach { m ->
            val (a, b) = BoostMath.splitGain(50, m)
            assertEquals(BoostMath.gainDb(50), a + b, 0.001f)
        }
        val bal = BoostMath.dynamicsFor(BalanceMode.BALANCED)
        val strong = BoostMath.dynamicsFor(BalanceMode.STRONG)
        assertTrue(strong.compRatio > bal.compRatio)
        assertTrue(strong.compThresholdDb < bal.compThresholdDb)
        BalanceMode.entries.forEach { assertTrue(BoostMath.dynamicsFor(it).limiterThresholdDb < 0f) } // limiter always below 0 dBFS
    }

    @Test fun voiceBoostOnlyInSpeechBandsAndClamped() {
        val centers = listOf(60, 230, 910, 3600, 14000)
        val out = BoostMath.finalEqLevels(listOf(0, 0, 0, 1400, 0), centers, -1500, 1500, voice = true)
        assertEquals(listOf(0, 0, 0, 1500, 0), out)
        val out2 = BoostMath.finalEqLevels(listOf(0, 0, 1000), listOf(500, 1000, 4000), -1500, 1500, voice = true)
        assertEquals(listOf(0, 400, 1400), out2)
        assertEquals(listOf(0, 0, 0), BoostMath.finalEqLevels(emptyList(), listOf(1, 2, 3), -1500, 1500, false))
    }

    @Test fun bandsFitDeviceCount() {
        assertEquals(listOf(1, 2, 0), BoostMath.fitBands(listOf(1, 2), 3))
        assertEquals(listOf(1), BoostMath.fitBands(listOf(1, 2), 1))
        assertEquals(listOf(100, -200, 0), BoostMath.decodeLevels(BoostMath.encodeLevels(listOf(100, -200, 0))))
        assertEquals(emptyList<Int>(), BoostMath.decodeLevels("garbage,,"))
    }

    @Test fun formats() {
        assertEquals("+3.5 dB", BoostMath.formatDb(350))
        assertEquals("-1.0 dB", BoostMath.formatDb(-100))
        assertEquals("0.0 dB", BoostMath.formatDb(0))
        assertEquals("60 Hz", BoostMath.formatHz(60_000))
        assertEquals("14 kHz", BoostMath.formatHz(14_000_000))
        assertEquals("3.6 kHz", BoostMath.formatHz(3_600_000))
        assertEquals("15:00", BoostMath.formatRemaining(15 * 60_000L))
        assertEquals("1:00:01", BoostMath.formatRemaining(3_601_000L))
        assertEquals("00:00", BoostMath.formatRemaining(-5))
    }

    @Test fun timerInputValidation() {
        assertTrue(BoostMath.validCustomMinutes(1))
        assertTrue(BoostMath.validCustomMinutes(720))
        assertFalse(BoostMath.validCustomMinutes(0))
        assertFalse(BoostMath.validCustomMinutes(721))
        assertFalse(BoostMath.validCustomMinutes(null))
    }

    @Test fun outputPriority() {
        assertEquals(OutputType.SPEAKER, OutputDevices.pickActive(listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE)))
        assertEquals(OutputType.BLUETOOTH, OutputDevices.pickActive(listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)))
        assertEquals(OutputType.WIRED, OutputDevices.pickActive(listOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_WIRED_HEADPHONES)))
        assertEquals(OutputType.USB, OutputDevices.pickActive(listOf(AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)))
    }
}
