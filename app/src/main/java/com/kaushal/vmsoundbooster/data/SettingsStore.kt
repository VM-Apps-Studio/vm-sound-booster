package com.kaushal.vmsoundbooster.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.kaushal.vmsoundbooster.audio.BalanceMode
import com.kaushal.vmsoundbooster.audio.BoostMath
import com.kaushal.vmsoundbooster.audio.BoostParams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** All settings and the live boost values, saved on this phone with Jetpack DataStore. */
data class AppSettings(
    val language: String = "hi",
    val theme: String = "dark",
    val accentScheme: String = "saffron",
    val amoled: Boolean = false,
    val safetyLimit: Int = BoostMath.DEFAULT_SAFETY_LIMIT,
    val highAccepted: Boolean = false,
    val restoreOnBoot: Boolean = false,
    val floatingEnabled: Boolean = false,
    val floatX: Int = -1,
    val floatY: Int = 300,
    val compatMode: Boolean = false,
    val simpleGainMode: Boolean = false,
    val notifyProfileChange: Boolean = true,
    val lastPresetId: Long = 0,
    val setupDone: Boolean = false,
    // live boost state (the "current" values; a preset copies into these)
    val enabled: Boolean = false,
    val boostPercent: Int = 0,
    val balance: String = BalanceMode.BALANCED.name,
    val voiceBoost: Boolean = false,
    val eqLevels: String = "",
    val bassStrength: Int = 0
) {
    fun params() = BoostParams(
        enabled = enabled, boostPercent = boostPercent, balance = BalanceMode.parse(balance),
        voiceBoost = voiceBoost, eqLevelsMb = BoostMath.decodeLevels(eqLevels), bassStrength = bassStrength
    )
}

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsStore private constructor(private val context: Context) {
    private object K {
        val language = stringPreferencesKey("language")
        val theme = stringPreferencesKey("theme")
        val accentScheme = stringPreferencesKey("accent_scheme")
        val amoled = booleanPreferencesKey("amoled")
        val safetyLimit = intPreferencesKey("safety_limit")
        val highAccepted = booleanPreferencesKey("high_accepted")
        val restoreOnBoot = booleanPreferencesKey("restore_on_boot")
        val floatingEnabled = booleanPreferencesKey("floating_enabled")
        val floatX = intPreferencesKey("float_x")
        val floatY = intPreferencesKey("float_y")
        val compatMode = booleanPreferencesKey("compat_mode")
        val simpleGainMode = booleanPreferencesKey("simple_gain_mode")
        val notifyProfileChange = booleanPreferencesKey("notify_profile_change")
        val lastPresetId = longPreferencesKey("last_preset_id")
        val setupDone = booleanPreferencesKey("setup_done")
        val enabled = booleanPreferencesKey("enabled")
        val boostPercent = intPreferencesKey("boost_percent")
        val balance = stringPreferencesKey("balance")
        val voiceBoost = booleanPreferencesKey("voice_boost")
        val eqLevels = stringPreferencesKey("eq_levels")
        val bassStrength = intPreferencesKey("bass_strength")
    }

    private val fastPrefs = context.getSharedPreferences("vmsb_boot", Context.MODE_PRIVATE)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    // Seed language and theme synchronously from lightweight SharedPreferences so App/Lang.wrap
    // never need runBlocking on DataStore at startup.
    private val _state = MutableStateFlow(
        AppSettings(
            language = fastPrefs.getString("language", "hi") ?: "hi",
            theme = fastPrefs.getString("theme", "dark") ?: "dark",
            accentScheme = fastPrefs.getString("accent_scheme", "saffron") ?: "saffron",
            amoled = fastPrefs.getBoolean("amoled", false)
        )
    )
    val state: StateFlow<AppSettings> = _state
    val current: AppSettings get() = _state.value

    private val loadJob: Job = ioScope.launch {
        val loaded = read(context.dataStore.data.first())
        mutex.withLock {
            _state.value = loaded
            syncFastPrefs(loaded)
        }
    }

    suspend fun awaitLoaded() {
        loadJob.join()
    }

    private fun read(p: Preferences) = AppSettings(
        language = p[K.language] ?: "hi",
        theme = p[K.theme] ?: "dark",
        accentScheme = p[K.accentScheme] ?: "saffron",
        amoled = p[K.amoled] ?: false,
        safetyLimit = BoostMath.normalizeSafetyLimit(p[K.safetyLimit] ?: BoostMath.DEFAULT_SAFETY_LIMIT),
        highAccepted = p[K.highAccepted] ?: false,
        restoreOnBoot = p[K.restoreOnBoot] ?: false,
        floatingEnabled = p[K.floatingEnabled] ?: false,
        floatX = p[K.floatX] ?: -1,
        floatY = p[K.floatY] ?: 300,
        compatMode = p[K.compatMode] ?: false,
        simpleGainMode = p[K.simpleGainMode] ?: false,
        notifyProfileChange = p[K.notifyProfileChange] ?: true,
        lastPresetId = p[K.lastPresetId] ?: 0,
        setupDone = p[K.setupDone] ?: false,
        enabled = p[K.enabled] ?: false,
        boostPercent = p[K.boostPercent] ?: 0,
        balance = p[K.balance] ?: BalanceMode.BALANCED.name,
        voiceBoost = p[K.voiceBoost] ?: false,
        eqLevels = p[K.eqLevels] ?: "",
        bassStrength = p[K.bassStrength] ?: 0
    )

    private fun syncFastPrefs(n: AppSettings) {
        fastPrefs.edit().putString("language", n.language).putString("theme", n.theme).putString("accent_scheme", n.accentScheme).putBoolean("amoled", n.amoled).apply()
    }

    /** Updates memory at once (so every surface sees it), then saves to DataStore when [persist] is true. */
    suspend fun update(persist: Boolean = true, transform: (AppSettings) -> AppSettings): AppSettings {
        loadJob.join()
        return mutex.withLock {
            val n = transform(_state.value)
            _state.value = n
            if (persist) write(n)
            n
        }
    }

    suspend fun persistCurrent() {
        loadJob.join()
        mutex.withLock {
            write(_state.value)
        }
    }

    private suspend fun write(n: AppSettings) {
        syncFastPrefs(n)
        context.dataStore.edit { p ->
            p[K.language] = n.language; p[K.theme] = n.theme; p[K.accentScheme] = n.accentScheme; p[K.amoled] = n.amoled; p[K.safetyLimit] = n.safetyLimit
            p[K.highAccepted] = n.highAccepted; p[K.restoreOnBoot] = n.restoreOnBoot
            p[K.floatingEnabled] = n.floatingEnabled; p[K.floatX] = n.floatX; p[K.floatY] = n.floatY
            p[K.compatMode] = n.compatMode; p[K.simpleGainMode] = n.simpleGainMode; p[K.notifyProfileChange] = n.notifyProfileChange
            p[K.lastPresetId] = n.lastPresetId; p[K.setupDone] = n.setupDone; p[K.enabled] = n.enabled
            p[K.boostPercent] = n.boostPercent; p[K.balance] = n.balance; p[K.voiceBoost] = n.voiceBoost
            p[K.eqLevels] = n.eqLevels; p[K.bassStrength] = n.bassStrength
        }
    }

    /** Erase all: back to factory values (first-run state). */
    suspend fun clear() {
        loadJob.join()
        mutex.withLock {
            context.dataStore.edit { it.clear() }
            val def = AppSettings()
            syncFastPrefs(def)
            _state.value = def
        }
    }

    companion object {
        @Volatile private var instance: SettingsStore? = null
        fun get(context: Context): SettingsStore = instance ?: synchronized(this) {
            instance ?: SettingsStore(context.applicationContext).also { instance = it }
        }
    }
}
