package com.kaushal.vmsoundbooster.audio

import android.content.Context
import android.media.AudioManager
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Which way the boost reaches other apps on this phone right now. Derived, never stored. */
enum class ActiveMethod { OFF, GLOBAL, PER_APP, PER_APP_WAITING, CAPTURE, PLAYER_ONLY, FAILED }

data class EngineStatus(
    val running: Boolean = false,
    val method: ActiveMethod = ActiveMethod.OFF,
    val globalAttached: Boolean = false,
    val globalDynamics: Boolean = false,
    val appSessions: Int = 0,
    val appPackages: List<String> = emptyList(),
    val ownSessions: Int = 0,
    val captureRunning: Boolean = false,
    /** The boost really in use: 0 when no gain effect is attached anywhere. */
    val appliedPercent: Int = 0,
    val lastError: String? = null
)

/** Real equalizer / bass facts of this phone, read once from a private probe session. */
data class EqInfo(
    val bandCount: Int,
    val minMb: Int,
    val maxMb: Int,
    val centersMilliHz: List<Int>,
    val presetNames: List<String>,
    val bassSupported: Boolean
) {
    val centersHz: List<Int> get() = centersMilliHz.map { it / 1000 }
    companion object { val NONE = EqInfo(0, -1500, 1500, emptyList(), emptyList(), false) }
}

/**
 * The method manager. Holds every effect chain (global mix, per-app sessions, own sessions such as the in-app
 * player and the capture output) and applies one [BoostParams] to all of them, ramping gain smoothly.
 * Screen code never touches audio effects directly.
 */
object AudioEngine {
    private const val TAG = "VMSB.Engine"
    private const val MIN_LIVE_UPDATE_MS = 50L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()

    private var global: EffectChain? = null
    private val appChains = LinkedHashMap<Int, Pair<EffectChain, String>>()
    private val ownChains = LinkedHashMap<Int, EffectChain>()
    private var params = BoostParams()
    @Volatile var simpleGainMode = false; private set
    private var rampJob: Job? = null
    private var throttleJob: Job? = null
    private var lastLiveApplyMs = 0L
    private var pendingEqApply = false
    @Volatile private var rampGen = 0L
    private var running = false
    private var capture: CaptureBooster? = null
    private var lastError: String? = null

    private val _status = MutableStateFlow(EngineStatus())
    val status: StateFlow<EngineStatus> = _status

    @Volatile private var eqInfoCache: EqInfo? = null

    // ---------------- lifecycle ----------------

    /** Turn the engine on: try the global output mix first; per-app sessions attach as apps announce them. */
    fun start(params: BoostParams, simpleGain: Boolean = this.simpleGainMode) = synchronized(lock) {
        this.params = params
        this.simpleGainMode = simpleGain
        if (!running) {
            running = true
            lastError = null
            val g = EffectChain(0, preferSimpleGain = simpleGainMode)
            val r = g.create()
            if (r.gainAttached) global = g else { g.release(); lastError = r.error }
        }
        applyAllLocked(ramp = false, applyEq = true)
        refreshStatusLocked()
    }

    /** Switch between DynamicsProcessing and LoudnessEnhancer safely by restarting active chains if running. */
    fun setSimpleGainMode(simpleGain: Boolean) = synchronized(lock) {
        if (this.simpleGainMode == simpleGain) return@synchronized
        this.simpleGainMode = simpleGain
        if (!running) return@synchronized
        val savedOwn = ownChains.keys.toList()
        val savedApps = appChains.mapValues { it.value.second }
        rampGen++
        rampJob?.cancel(); rampJob = null
        throttleJob?.cancel(); throttleJob = null
        global?.release(); global = null
        appChains.values.forEach { it.first.release() }; appChains.clear()
        ownChains.values.forEach { it.release() }; ownChains.clear()
        lastError = null
        val g = EffectChain(0, preferSimpleGain = simpleGainMode)
        val r = g.create()
        if (r.gainAttached) global = g else { g.release(); lastError = r.error }
        savedOwn.forEach { id -> pendingOwn.add(id) }
        savedApps.forEach { (id, pkg) ->
            val c = EffectChain(id, preferSimpleGain = simpleGainMode)
            val ar = c.create()
            if (ar.gainAttached || ar.equalizer) appChains[id] = c to pkg else c.release()
        }
        applyAllLocked(ramp = false, applyEq = true)
        refreshStatusLocked()
    }

    /** Boost OFF: release every effect. */
    fun stop() = synchronized(lock) {
        running = false
        rampGen++
        rampJob?.cancel(); rampJob = null
        throttleJob?.cancel(); throttleJob = null
        pendingEqApply = false
        global?.release(); global = null
        appChains.values.forEach { it.first.release() }; appChains.clear()
        ownChains.values.forEach { it.release() }
        // keep own session ids registered (player may still exist) but without effects
        val ids = ownChains.keys.toList(); ownChains.clear(); ids.forEach { pendingOwn.add(it) }
        capture?.stop(); capture = null
        refreshStatusLocked()
    }

    private val pendingOwn = LinkedHashSet<Int>()

    fun isRunning() = running

    fun update(newParams: BoostParams, instant: Boolean = false) = synchronized(lock) {
        val gainChanged = newParams.boostPercent != params.boostPercent || newParams.balance != params.balance
        val eqBassChanged = newParams.eqLevelsMb != params.eqLevelsMb ||
            newParams.voiceBoost != params.voiceBoost ||
            newParams.bassStrength != params.bassStrength
        params = newParams
        if (running && (gainChanged || eqBassChanged || pendingOwn.isNotEmpty())) {
            if (instant) {
                val now = SystemClock.elapsedRealtime()
                val elapsed = now - lastLiveApplyMs
                if (eqBassChanged) pendingEqApply = true
                if (elapsed >= MIN_LIVE_UPDATE_MS) {
                    lastLiveApplyMs = now
                    throttleJob?.cancel(); throttleJob = null
                    val doEq = pendingEqApply
                    pendingEqApply = false
                    applyAllLocked(ramp = false, applyEq = doEq)
                } else if (throttleJob == null || throttleJob?.isActive != true) {
                    val waitMs = MIN_LIVE_UPDATE_MS - elapsed
                    throttleJob = scope.launch {
                        delay(waitMs)
                        synchronized(lock) {
                            if (running) {
                                lastLiveApplyMs = SystemClock.elapsedRealtime()
                                val doEq = pendingEqApply
                                pendingEqApply = false
                                applyAllLocked(ramp = false, applyEq = doEq)
                            }
                        }
                    }
                }
            } else {
                throttleJob?.cancel(); throttleJob = null
                val doEq = eqBassChanged || pendingEqApply
                pendingEqApply = false
                applyAllLocked(ramp = gainChanged, applyEq = doEq)
            }
        }
        refreshStatusLocked()
    }

    // ---------------- per-app sessions (method 2) ----------------

    /** How many OPEN_AUDIO_EFFECT_CONTROL_SESSION announcements arrived since the app started (diagnostics). */
    @Volatile var broadcastsSeen = 0; private set

    fun onAppSessionOpened(sessionId: Int, pkg: String?) = synchronized(lock) {
        broadcastsSeen++
        if (sessionId <= 0 || !running || appChains.containsKey(sessionId) || ownChains.containsKey(sessionId)) return@synchronized
        val c = EffectChain(sessionId, preferSimpleGain = simpleGainMode)
        val r = c.create()
        if (r.gainAttached || r.equalizer) {
            appChains[sessionId] = c to (pkg ?: "?")
            // If global mix is active, keep per-app chain neutral to avoid double-boosting.
            if (global == null) applyChain(c, params) else applyNeutral(c, params.balance)
        } else { c.release(); lastError = r.error }
        refreshStatusLocked()
    }

    fun onAppSessionClosed(sessionId: Int) = synchronized(lock) {
        appChains.remove(sessionId)?.first?.release()
        refreshStatusLocked()
    }

    // ---------------- own sessions: in-app player, test tone, capture output ----------------

    fun attachOwn(sessionId: Int) = synchronized(lock) {
        if (sessionId <= 0) return@synchronized
        if (!running) { pendingOwn.add(sessionId); refreshStatusLocked(); return@synchronized }
        if (ownChains.containsKey(sessionId)) return@synchronized
        val c = EffectChain(sessionId, preferSimpleGain = simpleGainMode)
        val r = c.create()
        ownChains[sessionId] = c
        if (!r.gainAttached) lastError = r.error
        if (global == null) applyChain(c, params) else applyNeutral(c, params.balance)
        refreshStatusLocked()
    }

    fun detachOwn(sessionId: Int) = synchronized(lock) {
        pendingOwn.remove(sessionId)
        ownChains.remove(sessionId)?.release()
        refreshStatusLocked()
    }

    /** Called by start()/applyAllLocked(): attach chains to own sessions that were registered while OFF. */
    private fun attachPendingLocked(): List<EffectChain> {
        if (pendingOwn.isEmpty()) return emptyList()
        val ids = pendingOwn.toList(); pendingOwn.clear()
        val added = mutableListOf<EffectChain>()
        ids.forEach { id ->
            if (!ownChains.containsKey(id)) {
                val c = EffectChain(id, preferSimpleGain = simpleGainMode)
                val r = c.create()
                ownChains[id] = c
                if (!r.gainAttached && r.error != null) lastError = r.error
                added += c
            }
        }
        return added
    }

    // ---------------- capture (method 3) ----------------

    fun setCapture(booster: CaptureBooster?) = synchronized(lock) {
        capture?.stop()
        capture = booster
        refreshStatusLocked()
    }

    fun captureRunning(): Boolean = capture?.isRunning == true

    // ---------------- applying ----------------

    private fun applyAllLocked(ramp: Boolean, applyEq: Boolean = true) {
        val newlyAttached = attachPendingLocked()
        val p = params
        // When global mix is active, it processes all sessions already; keep session-level chains neutral
        // so audio is never double-boosted or double-compressed.
        val g = global
        val activeChains = if (g != null) listOf(g) else (appChains.values.map { it.first } + ownChains.values)
        if (g != null) {
            val sessionChains = appChains.values.map { it.first } + ownChains.values
            if (applyEq) sessionChains.forEach { applyNeutral(it, p.balance) }
            else newlyAttached.forEach { applyNeutral(it, p.balance) }
        }

        if (applyEq) {
            activeChains.forEach { c -> applyEqBass(c, p) }
        } else if (g == null && newlyAttached.isNotEmpty()) {
            newlyAttached.forEach { c -> applyEqBass(c, p) }
        }
        val gen = ++rampGen
        rampJob?.cancel()
        rampJob = null
        val target = BoostMath.gainMb(p.boostPercent)
        if (!ramp) {
            activeChains.forEach { it.applyGain(target, p.balance) }
            return
        }
        val from = activeChains.associateWith { it.gainMb }
        rampJob = scope.launch {
            for (i in 1..BoostMath.RAMP_STEPS) {
                if (gen != rampGen) return@launch
                var active = true
                synchronized(lock) {
                    if (gen != rampGen || !running) {
                        active = false
                    } else {
                        activeChains.forEach { c ->
                            if (!c.released) {
                                val f = from[c] ?: 0
                                c.applyGain(f + (target - f) * i / BoostMath.RAMP_STEPS, p.balance)
                            }
                        }
                    }
                }
                if (!active) return@launch
                if (i < BoostMath.RAMP_STEPS) delay(BoostMath.RAMP_MS / BoostMath.RAMP_STEPS)
            }
        }
    }

    private fun applyChain(c: EffectChain, p: BoostParams) {
        applyEqBass(c, p)
        c.applyGain(BoostMath.gainMb(p.boostPercent), p.balance)
    }

    private fun applyNeutral(c: EffectChain, mode: BalanceMode) {
        val n = c.bandCount()
        if (n > 0) c.applyEq(List(n) { 0 })
        c.applyBass(0)
        c.applyGain(0, mode)
    }

    private fun applyEqBass(c: EffectChain, p: BoostParams) {
        val n = c.bandCount()
        if (n > 0) {
            val (mn, mx) = c.bandRange()
            c.applyEq(BoostMath.finalEqLevels(BoostMath.fitBands(p.eqLevelsMb, n), c.centers().map { it / 1000 }, mn, mx, p.voiceBoost))
        }
        c.applyBass(p.bassStrength)
    }

    private fun refreshStatusLocked() {
        val cap = capture?.isRunning == true
        val g = global
        val apps = appChains.values.filter { it.first.report.gainAttached }
        val own = ownChains.values.filter { it.report.gainAttached }
        val method = when {
            !running -> ActiveMethod.OFF
            cap -> ActiveMethod.CAPTURE
            g != null -> ActiveMethod.GLOBAL
            apps.isNotEmpty() -> ActiveMethod.PER_APP
            own.isNotEmpty() -> ActiveMethod.PLAYER_ONLY
            else -> ActiveMethod.PER_APP_WAITING
        }
        val anyGain = running && (g != null || apps.isNotEmpty() || own.isNotEmpty() || cap)
        _status.value = EngineStatus(
            running = running, method = method, globalAttached = g != null,
            globalDynamics = g?.report?.dynamics == true,
            appSessions = apps.size, appPackages = apps.map { it.second }.distinct(),
            ownSessions = own.size, captureRunning = cap,
            appliedPercent = if (anyGain) params.boostPercent else 0,
            lastError = lastError
        )
    }

    fun refreshStatus() = synchronized(lock) { refreshStatusLocked() }

    // ---------------- device facts ----------------

    fun eqInfo(context: Context): EqInfo {
        eqInfoCache?.let { return it }
        val am = context.getSystemService(AudioManager::class.java)
        val session = try { am.generateAudioSessionId() } catch (t: Throwable) { 0 }
        var info = EqInfo.NONE
        if (session > 0) {
            try {
                val e = Equalizer(0, session)
                val n = e.numberOfBands.toInt()
                val r = e.bandLevelRange
                info = info.copy(
                    bandCount = n, minMb = r[0].toInt(), maxMb = r[1].toInt(),
                    centersMilliHz = (0 until n).map { e.getCenterFreq(it.toShort()) },
                    presetNames = (0 until e.numberOfPresets).map { e.getPresetName(it.toShort()) }
                )
                e.release()
            } catch (t: Throwable) { Log.w(TAG, "eq probe failed: $t") }
            try {
                val b = BassBoost(0, session)
                info = info.copy(bassSupported = b.strengthSupported)
                b.release()
            } catch (t: Throwable) { Log.w(TAG, "bass probe failed: $t") }
        }
        if (info.bandCount > 0 || info.bassSupported) {
            eqInfoCache = info
        }
        return info
    }

    /** Band levels of a built-in device equalizer preset, read from a private probe session. */
    fun devicePresetLevels(context: Context, index: Int): List<Int>? {
        val am = context.getSystemService(AudioManager::class.java)
        val session = try { am.generateAudioSessionId() } catch (t: Throwable) { return null }
        return try {
            val e = Equalizer(0, session)
            e.usePreset(index.toShort())
            val levels = (0 until e.numberOfBands).map { e.getBandLevel(it.toShort()).toInt() }
            e.release(); levels
        } catch (t: Throwable) { null }
    }

    /** Current params (read-only copy) for diagnostics. */
    fun currentParams(): BoostParams = params
}
