package com.kaushal.vmsoundbooster.audio

import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import android.util.Log

/**
 * The effect chain for ONE audio session: gain + compressor + limiter (DynamicsProcessing, API 28+),
 * or LoudnessEnhancer when DynamicsProcessing is not available or simple gain mode is chosen,
 * plus Equalizer and BassBoost.
 * Every create call is guarded; [report] says honestly what really attached.
 */
class EffectChain(
    val sessionId: Int,
    private val priority: Int = PRIORITY,
    private val preferSimpleGain: Boolean = false
) {

    data class Report(
        val dynamics: Boolean,
        val loudness: Boolean,
        val equalizer: Boolean,
        val bass: Boolean,
        val bassStrengthSupported: Boolean,
        val hasControl: Boolean,
        val error: String?
    ) {
        /** True when some effect can actually raise the level. */
        val gainAttached: Boolean get() = dynamics || loudness
    }

    private var dp: DynamicsProcessing? = null
    private var le: LoudnessEnhancer? = null
    private var eq: Equalizer? = null
    private var bass: BassBoost? = null
    private var currentGainMb = Int.MIN_VALUE
    private var currentMode: BalanceMode? = null
    private var currentEqEnabled: Boolean? = null
    private var currentBassStrength = Int.MIN_VALUE
    private var currentBassEnabled: Boolean? = null
    var report: Report = Report(false, false, false, false, false, false, "not created"); private set
    var released = false; private set

    fun create(): Report {
        var err: String? = null
        if (!preferSimpleGain && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            dp = try { buildDynamics() } catch (t: Throwable) { err = "DynamicsProcessing: ${t.javaClass.simpleName}"; null }
        }
        if (dp == null) {
            le = try { LoudnessEnhancer(sessionId).also { it.setTargetGain(0); it.enabled = true } } catch (t: Throwable) {
                err = (err?.let { "$it; " } ?: "") + "LoudnessEnhancer: ${t.javaClass.simpleName}"; null
            }
        }
        eq = try { Equalizer(priority, sessionId) } catch (t: Throwable) { null }
        bass = try { BassBoost(priority, sessionId) } catch (t: Throwable) { null }
        val control = listOfNotNull<AudioEffect>(dp, le).any { safe { it.hasControl() } == true }
        report = Report(
            dynamics = dp != null, loudness = le != null, equalizer = eq != null, bass = bass != null,
            bassStrengthSupported = bass?.let { safe { it.strengthSupported } } == true,
            hasControl = control, error = err
        )
        Log.i(TAG, "session=$sessionId simple=$preferSimpleGain report=$report")
        return report
    }

    private fun buildDynamics(): DynamicsProcessing {
        val cfg = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_TIME_RESOLUTION, 2,
            false, 0, true, 1, false, 0, true
        ).setPreferredFrameDuration(10f).build()
        val p = DynamicsProcessing(priority, sessionId, cfg)
        // Configure MBC and Limiter stages before enabling to avoid uninitialized DSP states.
        val spec = BoostMath.dynamicsFor(BalanceMode.BALANCED)
        p.setMbcBandAllChannelsTo(0, DynamicsProcessing.MbcBand(
            true, 20_000f, spec.attackMs, spec.releaseMs, spec.compRatio, spec.compThresholdDb,
            6f, -90f, 1f, 0f, 0f
        ))
        p.setLimiterAllChannelsTo(DynamicsProcessing.Limiter(
            true, true, 0, 1f, 60f, spec.limiterRatio, spec.limiterThresholdDb, 0f
        ))
        p.setInputGainAllChannelsTo(0f)
        p.enabled = true
        currentMode = BalanceMode.BALANCED
        return p
    }

    /** Apply dynamics (compressor + limiter) when mode changes, and the given total gain in millibels. */
    fun applyGain(totalMb: Int, mode: BalanceMode) {
        if (released) return
        if (totalMb == currentGainMb && mode == currentMode) return
        val d = dp
        if (d != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            safe {
                if (mode != currentMode) {
                    val spec = BoostMath.dynamicsFor(mode)
                    d.setMbcBandAllChannelsTo(0, DynamicsProcessing.MbcBand(
                        true, 20_000f, spec.attackMs, spec.releaseMs, spec.compRatio, spec.compThresholdDb,
                        6f, -90f, 1f, 0f, 0f
                    ))
                    d.setLimiterAllChannelsTo(DynamicsProcessing.Limiter(
                        true, true, 0, 1f, 60f, spec.limiterRatio, spec.limiterThresholdDb, 0f
                    ))
                    currentMode = mode
                }
                if (totalMb != currentGainMb) {
                    d.setInputGainAllChannelsTo(totalMb / 100f)
                }
            }
        }
        if (totalMb != currentGainMb) {
            le?.let { l -> safe { l.setTargetGain(totalMb) } }
            currentGainMb = totalMb
        }
    }

    val gainMb: Int get() = if (currentGainMb == Int.MIN_VALUE) 0 else currentGainMb

    // ---- Equalizer ----
    fun bandCount(): Int = eq?.let { safe { it.numberOfBands.toInt() } } ?: 0
    fun bandRange(): Pair<Int, Int> = eq?.let { e -> safe { e.bandLevelRange.let { it[0].toInt() to it[1].toInt() } } } ?: (-1500 to 1500)
    fun centers(): List<Int> = (0 until bandCount()).map { b -> eq?.let { safe { it.getCenterFreq(b.toShort()) } } ?: 0 }
    fun presetNames(): List<String> = eq?.let { e ->
        safe { (0 until e.numberOfPresets).map { e.getPresetName(it.toShort()) } }
    } ?: emptyList()

    /** Returns the band levels the device reports after applying a built-in preset. */
    fun useDevicePreset(index: Int): List<Int>? {
        val e = eq ?: return null
        return safe {
            e.usePreset(index.toShort())
            (0 until e.numberOfBands).map { e.getBandLevel(it.toShort()).toInt() }
        }
    }

    fun applyEq(levels: List<Int>) {
        if (released) return
        val e = eq ?: return
        val needOn = levels.any { it != 0 }
        safe {
            if (needOn) {
                levels.forEachIndexed { i, mb -> if (i < e.numberOfBands) e.setBandLevel(i.toShort(), mb.toShort()) }
            }
            if (currentEqEnabled != needOn) {
                e.enabled = needOn
                currentEqEnabled = needOn
            }
        }
    }

    fun applyBass(strength: Int) {
        if (released) return
        val b = bass ?: return
        val clamped = strength.coerceIn(0, 1000)
        val needOn = clamped > 0
        if (clamped == currentBassStrength && needOn == currentBassEnabled) return
        safe {
            if (b.strengthSupported) {
                if (clamped != currentBassStrength) {
                    b.setStrength(clamped.toShort())
                    currentBassStrength = clamped
                }
                if (needOn != currentBassEnabled) {
                    b.enabled = needOn
                    currentBassEnabled = needOn
                }
            }
        }
    }

    fun release() {
        if (released) return
        released = true
        listOfNotNull<AudioEffect>(dp, le, eq, bass).forEach { e -> safe { e.enabled = false }; safe { e.release() } }
        dp = null; le = null; eq = null; bass = null
        currentMode = null
        currentGainMb = Int.MIN_VALUE
        currentEqEnabled = null
        currentBassStrength = Int.MIN_VALUE
        currentBassEnabled = null
    }

    private inline fun <T> safe(block: () -> T): T? = try { block() } catch (t: Throwable) { Log.w(TAG, "effect call failed: $t"); null }

    companion object {
        const val TAG = "VMSB.Chain"
        const val PRIORITY = 1000
    }
}
