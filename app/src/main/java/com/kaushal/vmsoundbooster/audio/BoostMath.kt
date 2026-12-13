package com.kaushal.vmsoundbooster.audio

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Balance / clarity: how strongly the compressor + limiter tame loud parts while quiet parts are raised. */
enum class BalanceMode { NATURAL, BALANCED, STRONG;
    companion object {
        fun parse(s: String?): BalanceMode = entries.firstOrNull { it.name == s } ?: BALANCED
    }
}

/** Compressor/limiter settings for one balance mode (all in dB / ms). */
data class DynamicsSpec(
    val compThresholdDb: Float,
    val compRatio: Float,
    val attackMs: Float,
    val releaseMs: Float,
    val limiterThresholdDb: Float,
    val limiterRatio: Float,
    val makeUpShareOfGain: Float
)

/** Everything the audio chain needs. One immutable value; the engine applies it to every attached session. */
data class BoostParams(
    val enabled: Boolean = false,
    val boostPercent: Int = 0,
    val balance: BalanceMode = BalanceMode.BALANCED,
    val voiceBoost: Boolean = false,
    /** Equalizer band levels in millibels, index = device band index. Empty = flat. */
    val eqLevelsMb: List<Int> = emptyList(),
    /** BassBoost strength 0..1000. */
    val bassStrength: Int = 0
)

/**
 * Pure rules of the boost. No Android classes here, so they are unit-tested and shared by every
 * surface (screen, notification, widget, tile, floating button).
 */
object BoostMath {
    /** 100 % boost = +12 dB of gain. 200 % (highest safety limit) = +24 dB. */
    const val DB_PER_100_PERCENT = 12f
    const val HIGH_MARK_PERCENT = 70
    val SAFETY_LIMITS = listOf(100, 150, 200)
    const val DEFAULT_SAFETY_LIMIT = 100
    const val STEP = 1
    const val RAMP_MS = 150L
    const val RAMP_STEPS = 10

    /** Speech range used by Voice Boost. */
    const val VOICE_LOW_HZ = 1_000
    const val VOICE_HIGH_HZ = 4_000
    const val VOICE_GAIN_MB = 400

    fun gainDb(percent: Int): Float = max(0, percent) * DB_PER_100_PERCENT / 100f
    fun gainMb(percent: Int): Int = (gainDb(percent) * 100f).roundToInt()

    fun clampPercent(percent: Int, safetyLimit: Int): Int = percent.coerceIn(0, max(0, safetyLimit))

    fun normalizeSafetyLimit(v: Int): Int = SAFETY_LIMITS.firstOrNull { it == v } ?: DEFAULT_SAFETY_LIMIT

    /** True when going to [to] crosses the high marker and the user has not confirmed yet. */
    fun needsHighWarning(to: Int, accepted: Boolean): Boolean = !accepted && to > HIGH_MARK_PERCENT

    /** A +/- step from the widget / notification never crosses the high marker without confirmation. */
    fun step(current: Int, delta: Int, safetyLimit: Int, highAccepted: Boolean): Int {
        val target = clampPercent(current + delta, safetyLimit)
        return if (!highAccepted && target > HIGH_MARK_PERCENT) min(target, HIGH_MARK_PERCENT) else target
    }

    fun dynamicsFor(mode: BalanceMode): DynamicsSpec = when (mode) {
        BalanceMode.NATURAL -> DynamicsSpec(-10f, 2f, 10f, 200f, -1.0f, 10f, 0.15f)
        BalanceMode.BALANCED -> DynamicsSpec(-18f, 3f, 5f, 150f, -1.0f, 15f, 0.30f)
        BalanceMode.STRONG -> DynamicsSpec(-26f, 5f, 2f, 100f, -0.5f, 25f, 0.45f)
    }

    /**
     * Input gain for DynamicsProcessing. Part of the boost becomes compressor make-up gain, so quiet parts are raised
     * more than loud parts ("balanced"). Returns (inputGainDb, postGainDb). Sum equals the user's boost gain.
     */
    fun splitGain(percent: Int, mode: BalanceMode): Pair<Float, Float> {
        val total = gainDb(percent)
        val post = total * dynamicsFor(mode).makeUpShareOfGain
        return (total - post) to post
    }

    /** Smooth ramp values from [fromMb] to [toMb] (inclusive of target), used to avoid loud jumps. */
    fun ramp(fromMb: Int, toMb: Int, steps: Int = RAMP_STEPS): List<Int> {
        if (fromMb == toMb || steps <= 1) return listOf(toMb)
        return (1..steps).map { i -> fromMb + ((toMb - fromMb) * i.toFloat() / steps).roundToInt() }
    }

    /** Final band levels: user levels + voice emphasis on bands whose centre is in speech range, clamped to range. */
    fun finalEqLevels(
        user: List<Int>, centersHz: List<Int>, minMb: Int, maxMb: Int, voice: Boolean
    ): List<Int> = centersHz.indices.map { i ->
        val base = user.getOrElse(i) { 0 }
        val add = if (voice && centersHz[i] in VOICE_LOW_HZ..VOICE_HIGH_HZ) VOICE_GAIN_MB else 0
        (base + add).coerceIn(minMb, maxMb)
    }

    /** Resize stored band levels to the device's real band count (extra dropped, missing = 0). */
    fun fitBands(levels: List<Int>, count: Int): List<Int> = List(max(0, count)) { levels.getOrElse(it) { 0 } }

    fun encodeLevels(levels: List<Int>): String = levels.joinToString(",")
    fun decodeLevels(s: String?): List<Int> =
        s.orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }

    /** dB with one decimal, e.g. "+3.5 dB". */
    fun formatDb(mb: Int): String {
        val db = mb / 100f
        val sign = if (db > 0f) "+" else ""
        return sign + String.format(java.util.Locale.US, "%.1f", db) + " dB"
    }

    fun formatHz(milliHz: Int): String {
        val hz = milliHz / 1000
        return if (hz >= 1000) String.format(java.util.Locale.US, "%.1f kHz", hz / 1000f).replace(".0 ", " ") else "$hz Hz"
    }

    /** Remaining timer as mm:ss or h:mm:ss. */
    fun formatRemaining(ms: Long): String {
        val total = max(0L, (ms + 999) / 1000)
        val h = total / 3600; val m = (total % 3600) / 60; val s = total % 60
        return if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(java.util.Locale.US, "%02d:%02d", m, s)
    }

    val TIMER_CHOICES_MIN = listOf(15, 30, 60, 120)
    fun validCustomMinutes(m: Int?): Boolean = m != null && m in 1..720
}
