package com.kaushal.vmsoundbooster.data

import android.content.Context
import androidx.room.withTransaction
import com.kaushal.vmsoundbooster.audio.BalanceMode
import com.kaushal.vmsoundbooster.audio.BoostMath
import com.kaushal.vmsoundbooster.audio.BoostParams
import com.kaushal.vmsoundbooster.audio.OutputType
import kotlinx.coroutines.flow.Flow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class Repository private constructor(context: Context) {
    val db = AppDatabase.get(context)
    val settings = SettingsStore.get(context)

    val presets: Flow<List<PresetEntity>> get() = db.presets().observeAll()
    val profiles: Flow<List<DeviceProfileEntity>> get() = db.profiles().observeAll()
    val playerItems: Flow<List<PlayerItemEntity>> get() = db.player().observeAll()

    suspend fun seedIfEmpty() {
        if (db.presets().all().isEmpty()) db.presets().insertAll(defaultPresets())
        val existing = db.profiles().all().map { it.outputType }.toSet()
        val missing = OutputType.entries.filter { it.name !in existing }
            .map { DeviceProfileEntity(it.name, enabled = false, presetId = null, boostPercent = null) }
        if (missing.isNotEmpty()) db.profiles().upsertAll(missing)
    }

    suspend fun normalPreset(): PresetEntity? = db.presets().byKey(KEY_NORMAL) ?: db.presets().all().firstOrNull()

    enum class NameCheck { OK, EMPTY, TOO_LONG, DUPLICATE }

    suspend fun checkName(name: String, exceptId: Long = 0): NameCheck {
        val n = name.trim()
        return when {
            n.isEmpty() -> NameCheck.EMPTY
            n.length > BackupCodec.MAX_NAME -> NameCheck.TOO_LONG
            db.presets().countName(n, exceptId) > 0 -> NameCheck.DUPLICATE
            else -> NameCheck.OK
        }
    }

    suspend fun createPreset(name: String, p: BoostParams): Long = db.presets().insert(
        PresetEntity(name = name.trim(), boostPercent = p.boostPercent, balance = p.balance.name, voiceBoost = p.voiceBoost,
            eqLevels = BoostMath.encodeLevels(p.eqLevelsMb), bassStrength = p.bassStrength, isDefault = false,
            sortOrder = db.presets().maxOrder() + 1)
    )

    suspend fun updatePreset(p: PresetEntity) = db.presets().update(p)

    suspend fun duplicate(p: PresetEntity, newName: String): Long =
        db.presets().insert(p.copy(id = 0, name = newName.trim(), isDefault = false, defaultKey = null, sortOrder = db.presets().maxOrder() + 1))

    suspend fun deletePreset(id: Long) = db.withTransaction {
        db.profiles().clearPreset(id)
        db.presets().delete(id)
    }

    suspend fun saveProfile(p: DeviceProfileEntity) = db.profiles().upsert(p)
    suspend fun profileFor(type: OutputType) = db.profiles().byType(type.name)

    // -------- backup --------
    suspend fun exportJson(): String = BackupCodec.encode(
        BackupData(settings.current, db.presets().all(), db.profiles().all(), nowStamp())
    )

    suspend fun restore(d: BackupData) {
        db.withTransaction {
            db.profiles().clear(); db.presets().clear()
            db.presets().insertAll(d.presets); db.profiles().upsertAll(d.profiles)
        }
        seedIfEmpty()
        val keep = settings.current
        settings.update { d.settings.copy(setupDone = keep.setupDone, enabled = keep.enabled) }
    }

    suspend fun eraseAll() {
        db.withTransaction { db.profiles().clear(); db.presets().clear(); db.player().clear() }
        settings.clear()
        seedIfEmpty()
    }

    // -------- player list --------
    suspend fun addPlayerItems(items: List<Triple<String, String, Boolean>>) {
        var order = db.player().maxOrder()
        db.player().insertAll(items.map { (uri, title, video) -> PlayerItemEntity(uri = uri, title = title, isVideo = video, sortOrder = ++order) })
    }
    suspend fun removePlayerItem(id: Long) = db.player().delete(id)
    suspend fun clearPlayer() = db.player().clear()

    companion object {
        const val KEY_NORMAL = "normal"
        const val KEY_MUSIC = "music"
        const val KEY_VIDEO = "video"
        const val KEY_CALL = "call"
        const val KEY_NIGHT = "night"

        /** Built-in presets. Empty name = show the translated default name. */
        fun defaultPresets() = listOf(
            PresetEntity(name = "", boostPercent = 0, balance = BalanceMode.BALANCED.name, voiceBoost = false, eqLevels = "", bassStrength = 0, isDefault = true, defaultKey = KEY_NORMAL, sortOrder = 0),
            PresetEntity(name = "", boostPercent = 40, balance = BalanceMode.NATURAL.name, voiceBoost = false, eqLevels = "", bassStrength = 300, isDefault = true, defaultKey = KEY_MUSIC, sortOrder = 1),
            PresetEntity(name = "", boostPercent = 50, balance = BalanceMode.BALANCED.name, voiceBoost = true, eqLevels = "", bassStrength = 0, isDefault = true, defaultKey = KEY_VIDEO, sortOrder = 2),
            PresetEntity(name = "", boostPercent = 30, balance = BalanceMode.NATURAL.name, voiceBoost = true, eqLevels = "", bassStrength = 0, isDefault = true, defaultKey = KEY_CALL, sortOrder = 3),
            PresetEntity(name = "", boostPercent = 25, balance = BalanceMode.STRONG.name, voiceBoost = false, eqLevels = "", bassStrength = 0, isDefault = true, defaultKey = KEY_NIGHT, sortOrder = 4)
        )

        fun nowStamp(): String = SimpleDateFormat("dd/MM/yyyy hh:mm a", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("Asia/Kolkata") }.format(Date())

        @Volatile private var instance: Repository? = null
        fun get(context: Context): Repository = instance ?: synchronized(this) {
            instance ?: Repository(context.applicationContext).also { instance = it }
        }
    }
}
