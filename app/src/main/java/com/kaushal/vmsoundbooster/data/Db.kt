package com.kaushal.vmsoundbooster.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import com.kaushal.vmsoundbooster.audio.BalanceMode
import com.kaushal.vmsoundbooster.audio.BoostMath
import com.kaushal.vmsoundbooster.audio.BoostParams
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "presets")
data class PresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val boostPercent: Int,
    val balance: String,
    val voiceBoost: Boolean,
    /** Equalizer band levels in millibels, comma separated, device band order. */
    val eqLevels: String,
    val bassStrength: Int,
    val isDefault: Boolean,
    /** Stable key for built-in presets (normal, music, video, call, night); null for user presets. */
    val defaultKey: String? = null,
    val sortOrder: Int = 0
) {
    fun toParams(enabled: Boolean) = BoostParams(
        enabled = enabled, boostPercent = boostPercent, balance = BalanceMode.parse(balance),
        voiceBoost = voiceBoost, eqLevelsMb = BoostMath.decodeLevels(eqLevels), bassStrength = bassStrength
    )
}

@Entity(tableName = "device_profiles")
data class DeviceProfileEntity(
    /** OutputType name: SPEAKER, WIRED, BLUETOOTH, USB. */
    @PrimaryKey val outputType: String,
    val enabled: Boolean,
    /** When set, this preset applies; otherwise [boostPercent] applies on top of current settings. */
    val presetId: Long?,
    val boostPercent: Int?
)

@Entity(tableName = "player_items")
data class PlayerItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uri: String,
    val title: String,
    val isVideo: Boolean,
    val sortOrder: Int
)

@Dao
interface PresetDao {
    @Query("SELECT * FROM presets ORDER BY sortOrder, id") fun observeAll(): Flow<List<PresetEntity>>
    @Query("SELECT * FROM presets ORDER BY sortOrder, id") suspend fun all(): List<PresetEntity>
    @Query("SELECT * FROM presets WHERE id = :id") suspend fun byId(id: Long): PresetEntity?
    @Query("SELECT * FROM presets WHERE defaultKey = :key LIMIT 1") suspend fun byKey(key: String): PresetEntity?
    @Query("SELECT COUNT(*) FROM presets WHERE name = :name COLLATE NOCASE AND id != :exceptId") suspend fun countName(name: String, exceptId: Long): Int
    @Query("SELECT COALESCE(MAX(sortOrder), 0) FROM presets") suspend fun maxOrder(): Int
    @Insert suspend fun insert(p: PresetEntity): Long
    @Insert suspend fun insertAll(p: List<PresetEntity>)
    @Update suspend fun update(p: PresetEntity)
    @Query("DELETE FROM presets WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM presets") suspend fun clear()
}

@Dao
interface ProfileDao {
    @Query("SELECT * FROM device_profiles") fun observeAll(): Flow<List<DeviceProfileEntity>>
    @Query("SELECT * FROM device_profiles") suspend fun all(): List<DeviceProfileEntity>
    @Query("SELECT * FROM device_profiles WHERE outputType = :type") suspend fun byType(type: String): DeviceProfileEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(p: DeviceProfileEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertAll(p: List<DeviceProfileEntity>)
    @Query("UPDATE device_profiles SET presetId = NULL WHERE presetId = :presetId") suspend fun clearPreset(presetId: Long)
    @Query("DELETE FROM device_profiles") suspend fun clear()
}

@Dao
interface PlayerDao {
    @Query("SELECT * FROM player_items ORDER BY sortOrder, id") fun observeAll(): Flow<List<PlayerItemEntity>>
    @Query("SELECT * FROM player_items ORDER BY sortOrder, id") suspend fun all(): List<PlayerItemEntity>
    @Query("SELECT COALESCE(MAX(sortOrder), 0) FROM player_items") suspend fun maxOrder(): Int
    @Insert suspend fun insertAll(p: List<PlayerItemEntity>)
    @Query("DELETE FROM player_items WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM player_items") suspend fun clear()
}

@Database(entities = [PresetEntity::class, DeviceProfileEntity::class, PlayerItemEntity::class], version = 1, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun presets(): PresetDao
    abstract fun profiles(): ProfileDao
    abstract fun player(): PlayerDao

    companion object {
        @Volatile private var instance: AppDatabase? = null
        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "vmsb.db")
                .build().also { instance = it }
        }
        fun resetForTests() { instance?.close(); instance = null }
    }
}
