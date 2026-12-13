package com.kaushal.vmsoundbooster.core

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.kaushal.vmsoundbooster.R
import com.kaushal.vmsoundbooster.audio.AudioEngine
import com.kaushal.vmsoundbooster.audio.BalanceMode
import com.kaushal.vmsoundbooster.audio.BoostMath
import com.kaushal.vmsoundbooster.audio.BoostParams
import com.kaushal.vmsoundbooster.audio.OutputType
import com.kaushal.vmsoundbooster.data.AppSettings
import com.kaushal.vmsoundbooster.data.PresetEntity
import com.kaushal.vmsoundbooster.data.Repository
import com.kaushal.vmsoundbooster.service.BoostService
import com.kaushal.vmsoundbooster.service.Notifier
import com.kaushal.vmsoundbooster.service.SurfaceUpdater
import com.kaushal.vmsoundbooster.util.Lang
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch

/**
 * The single source of truth for boost actions. Every surface (Home, floating panel, notification, widget,
 * Quick Settings tile, boot receiver, timer, device profiles) calls these functions, so one rule lives in one place.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
object BoostController {
    private const val TAG = "VMSB.Ctrl"
    private lateinit var app: Context
    lateinit var repo: Repository; private set
    /** Serial: actions run strictly in the order they were made (slider moves never reorder). */
    private val serial = Dispatchers.Default.limitedParallelism(1)
    val scope = CoroutineScope(SupervisorJob() + serial)
    private var initialized = false

    private val _activePreset = MutableStateFlow<PresetEntity?>(null)
    val activePreset: StateFlow<PresetEntity?> = _activePreset
    private val _output = MutableStateFlow(OutputType.SPEAKER)
    /** Connected output type (derived from the system, never stored). */
    val output: StateFlow<OutputType> = _output
    private val _timerEnd = MutableStateFlow(0L)
    /** Timer end in elapsedRealtime ms; 0 = no timer. Held in memory only. */
    val timerEnd: StateFlow<Long> = _timerEnd
    private var timerJob: Job? = null
    @Volatile var inCall = false; private set

    /** MediaProjection consent result for compatibility mode (memory only; Android requires asking again after restart). */
    @Volatile var projectionResultCode: Int = 0
    @Volatile var projectionData: Intent? = null

    val settings get() = repo.settings.state
    val current: AppSettings get() = repo.settings.current

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        app = context.applicationContext
        repo = Repository.get(app)
        scope.launch {
            repo.settings.awaitLoaded()
            repo.seedIfEmpty()
            _activePreset.value = repo.db.presets().byId(current.lastPresetId) ?: repo.normalPreset()
        }
        scope.launch {
            combine(repo.settings.state, AudioEngine.status, _activePreset, _timerEnd, _output) { _, _, _, _, _ -> Unit }
                .debounce(200)
                .collect { SurfaceUpdater.refreshAll(app) }
        }
    }

    // ---------------- main boost ----------------

    fun setEnabled(on: Boolean) = scope.launch { setEnabledInternal(on) }

    /** Reads the state inside the serial queue, so a cold start (widget/notification) toggles the real value. */
    fun toggle() = scope.launch { setEnabledInternal(!current.enabled) }

    private suspend fun setEnabledInternal(on: Boolean) {
        val s = repo.settings.update { it.copy(enabled = on) }
        applyEffects(s, instant = false)
        if (!on) { cancelTimerInternal() }
        ensureService(s)
    }

    enum class SetResult { OK, NEEDS_HIGH_WARNING, CLAMPED }

    /** Called from screens. Returns NEEDS_HIGH_WARNING (nothing changed) when the user must confirm first. */
    fun requestBoost(percent: Int, persist: Boolean = true, instant: Boolean = !persist): SetResult {
        val s = current
        val target = BoostMath.clampPercent(percent, s.safetyLimit)
        if (BoostMath.needsHighWarning(target, s.highAccepted)) return SetResult.NEEDS_HIGH_WARNING
        setBoostInternal(target, persist = persist, instant = instant)
        return if (target != percent) SetResult.CLAMPED else SetResult.OK
    }

    fun commitSettings() = scope.launch { repo.settings.persistCurrent() }

    fun setSafetyLimit(limit: Int) = scope.launch {
        val norm = BoostMath.normalizeSafetyLimit(limit)
        val s = repo.settings.update { it.copy(safetyLimit = norm, boostPercent = it.boostPercent.coerceAtMost(norm)) }
        applyEffects(s, instant = false)
    }

    fun onRestored() = scope.launch {
        _activePreset.value = repo.db.presets().byId(current.lastPresetId) ?: repo.normalPreset()
        AudioEngine.setSimpleGainMode(current.simpleGainMode)
        applyEffects(current, instant = true)
    }

    fun acceptHighWarning(thenPercent: Int?) = scope.launch {
        repo.settings.update { it.copy(highAccepted = true) }
        thenPercent?.let { requestBoost(it) }
    }

    /** +/- from notification, widget, floating panel: never crosses the high marker without confirmation. */
    fun step(delta: Int) = scope.launch {
        val s0 = current
        val p = BoostMath.step(s0.boostPercent, delta, s0.safetyLimit, s0.highAccepted)
        applyEffects(repo.settings.update { it.copy(boostPercent = p) }, false)
        ensureService()
    }

    private fun setBoostInternal(p: Int, persist: Boolean, instant: Boolean) = scope.launch {
        val s = repo.settings.update(persist = persist) { it.copy(boostPercent = p) }
        applyEffects(s, instant = instant)
    }

    fun setBalance(mode: BalanceMode) = scope.launch {
        applyEffects(repo.settings.update { it.copy(balance = mode.name) }, false)
    }

    fun setVoice(on: Boolean) = scope.launch {
        applyEffects(repo.settings.update { it.copy(voiceBoost = on) }, true)
    }

    fun setEq(levels: List<Int>, persist: Boolean = true) = scope.launch {
        applyEffects(repo.settings.update(persist = persist) { it.copy(eqLevels = BoostMath.encodeLevels(levels)) }, true)
    }

    fun setBass(strength: Int, persist: Boolean = true) = scope.launch {
        applyEffects(repo.settings.update(persist = persist) { it.copy(bassStrength = strength.coerceIn(0, 1000)) }, true)
    }

    // ---------------- presets ----------------

    fun applyPreset(id: Long, instant: Boolean = false) = scope.launch { applyPresetInternal(id, instant) }

    private suspend fun applyPresetInternal(id: Long, instant: Boolean) {
        val p = repo.db.presets().byId(id) ?: repo.normalPreset() ?: return
        val s0 = current
        var boost = BoostMath.clampPercent(p.boostPercent, s0.safetyLimit)
        if (!s0.highAccepted) boost = boost.coerceAtMost(BoostMath.HIGH_MARK_PERCENT)
        val s = repo.settings.update {
            it.copy(lastPresetId = p.id, boostPercent = boost, balance = p.balance, voiceBoost = p.voiceBoost,
                eqLevels = p.eqLevels, bassStrength = p.bassStrength)
        }
        _activePreset.value = p
        applyEffects(s, instant)
    }

    /** Next preset in the list (floating panel / quick switch). */
    fun nextPreset() = scope.launch {
        val all = repo.db.presets().all()
        if (all.isEmpty()) return@launch
        val i = all.indexOfFirst { it.id == _activePreset.value?.id }
        applyPresetInternal(all[(i + 1).mod(all.size)].id, false)
    }

    /** Reset to Normal: boost 0 % at once (no ramp), flat equalizer, no bass, no voice boost. */
    fun resetToNormal() = scope.launch {
        val n = repo.normalPreset()
        if (n != null) applyPresetInternal(n.id, instant = true)
        else applyEffects(repo.settings.update { it.copy(boostPercent = 0, eqLevels = "", bassStrength = 0, voiceBoost = false) }, true)
        ensureService()
    }

    /** Completely exit background boost: turn boost off, hide floating dot, cancel timer, stop service. */
    fun exitApp() = scope.launch {
        val s = repo.settings.update { it.copy(enabled = false, floatingEnabled = false) }
        cancelTimerInternal()
        applyEffects(s, instant = true)
        BoostService.instance?.stopSelfNow()
        SurfaceUpdater.refreshAll(app)
    }

    /** After a preset was edited or deleted. */
    fun onPresetDeleted(id: Long) = scope.launch {
        if (_activePreset.value?.id == id || current.lastPresetId == id) {
            repo.normalPreset()?.let { applyPresetInternal(it.id, false) }
        }
    }

    fun onPresetEdited(p: PresetEntity) = scope.launch {
        if (_activePreset.value?.id == p.id) applyPresetInternal(p.id, false)
    }

    fun refreshActivePreset() = scope.launch {
        _activePreset.value = repo.db.presets().byId(current.lastPresetId) ?: repo.normalPreset()
    }

    // ---------------- timer ----------------

    fun startTimer(minutes: Int) = scope.launch {
        _timerEnd.value = SystemClock.elapsedRealtime() + minutes * 60_000L
        runTimer()
        ensureService(current)
    }

    fun extendTimer(minutes: Int) = scope.launch {
        val base = if (_timerEnd.value > 0) _timerEnd.value else SystemClock.elapsedRealtime()
        _timerEnd.value = base + minutes * 60_000L
        runTimer()
        ensureService(current)
    }

    fun cancelTimer() = scope.launch { cancelTimerInternal(); ensureService(current) }

    private fun cancelTimerInternal() { timerJob?.cancel(); timerJob = null; _timerEnd.value = 0 }

    private fun runTimer() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (_timerEnd.value > 0) {
                if (SystemClock.elapsedRealtime() >= _timerEnd.value) {
                    _timerEnd.value = 0
                    val s = repo.settings.update { it.copy(enabled = false) }
                    applyEffects(s, false)
                    Notifier.event(app, Lang.wrap(app).getString(R.string.notif_timer_done))
                    ensureService(s)
                    break
                }
                delay(1000)
            }
        }
    }

    fun timerRemainingMs(): Long = if (_timerEnd.value > 0) (_timerEnd.value - SystemClock.elapsedRealtime()).coerceAtLeast(0) else 0

    // ---------------- output devices ----------------

    fun onOutputChanged(type: OutputType, initial: Boolean = false) = scope.launch {
        if (type == _output.value && !initial) return@launch
        _output.value = type
        if (initial) return@launch
        val prof = repo.profileFor(type) ?: return@launch
        if (!prof.enabled) return@launch
        val ctx = Lang.wrap(app)
        when {
            prof.presetId != null -> applyPresetInternal(prof.presetId, false)
            prof.boostPercent != null -> {
                var b = BoostMath.clampPercent(prof.boostPercent, current.safetyLimit)
                if (!current.highAccepted) b = b.coerceAtMost(BoostMath.HIGH_MARK_PERCENT)
                applyEffects(repo.settings.update { it.copy(boostPercent = b) }, false)
            }
            else -> return@launch
        }
        if (current.notifyProfileChange) Notifier.event(app, ctx.getString(R.string.notif_profile_applied, Lang.output(ctx, type)))
    }

    fun onCallStateChanged(mode: Int) = scope.launch {
        val call = mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
        if (call != inCall) { inCall = call; applyEffects(current, true) }
    }

    // ---------------- compatibility mode ----------------

    fun setSimpleGainMode(on: Boolean) = scope.launch {
        repo.settings.update { it.copy(simpleGainMode = on) }
        AudioEngine.setSimpleGainMode(on)
    }

    fun setCompat(on: Boolean) = scope.launch {
        val s = repo.settings.update { it.copy(compatMode = on) }
        if (!on) { projectionData = null; AudioEngine.setCapture(null) }
        BoostService.instance?.onCompatChanged()
        ensureService(s)
    }

    fun setFloating(on: Boolean) = scope.launch {
        val s = repo.settings.update { it.copy(floatingEnabled = on) }
        ensureService(s)
        BoostService.instance?.onFloatingChanged()
    }

    fun saveBubblePosition(x: Int, y: Int) = scope.launch { repo.settings.update { it.copy(floatX = x, floatY = y) } }

    // ---------------- engine + service ----------------

    /** Params actually sent to the audio chain (call audio is left alone unless the Call preset is chosen). */
    fun effectiveParams(s: AppSettings): BoostParams {
        val p = s.params()
        return if (inCall && _activePreset.value?.defaultKey != Repository.KEY_CALL) p.copy(boostPercent = 0) else p
    }

    private fun applyEffects(s: AppSettings, instant: Boolean) {
        if (s.enabled) {
            if (!AudioEngine.isRunning()) AudioEngine.start(effectiveParams(s), s.simpleGainMode) else AudioEngine.update(effectiveParams(s), instant)
        } else if (AudioEngine.isRunning()) {
            AudioEngine.stop()
        } else {
            AudioEngine.update(effectiveParams(s), true)
        }
    }

    fun needsService(s: AppSettings = current) = s.enabled || s.floatingEnabled || _timerEnd.value > 0

    fun ensureService(s: AppSettings = current) {
        val need = needsService(s)
        val svc = BoostService.instance
        if (need && svc == null) {
            try {
                ContextCompat.startForegroundService(app, Intent(app, BoostService::class.java).setAction(BoostService.ACTION_REFRESH))
            } catch (t: Throwable) {
                // Android may refuse starting a foreground service from the background (e.g. some tile/boot cases).
                Log.w(TAG, "service start refused: $t")
            }
        } else if (!need && svc != null) {
            svc.stopSelfNow()
        } else svc?.refresh()
    }

    /** Called when the app or service starts: restore engine state. Boost resumes only when allowed. */
    fun restoreOnStart(fromBoot: Boolean) = scope.launch {
        repo.settings.awaitLoaded()
        val s = current
        if (fromBoot) {
            if (!s.restoreOnBoot) { repo.settings.update { it.copy(enabled = false) }; return@launch }
            applyPresetInternal(s.lastPresetId, true)
            val n = repo.settings.update { it.copy(enabled = true) }
            applyEffects(n, true); ensureService(n)
            return@launch
        }
        if (s.enabled && !s.restoreOnBoot && !AudioEngine.isRunning()) {
            // The process was killed while boost was ON and "Restore boost" is OFF: stay OFF (honest state).
            val n = repo.settings.update { it.copy(enabled = false) }
            ensureService(n)
        } else if (s.enabled) { applyEffects(s, true); ensureService(s) }
        else if (s.floatingEnabled) ensureService(s)
    }

    /** Erase all my data. */
    fun eraseAll(done: () -> Unit) = scope.launch {
        cancelTimerInternal()
        AudioEngine.stop()
        projectionData = null
        AudioEngine.setCapture(null)
        repo.eraseAll()
        _activePreset.value = repo.normalPreset()
        BoostService.instance?.stopSelfNow()
        kotlinx.coroutines.withContext(Dispatchers.Main) { done() }
    }
}
