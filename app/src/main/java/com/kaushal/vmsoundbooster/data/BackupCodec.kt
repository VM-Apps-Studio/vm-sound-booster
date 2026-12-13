package com.kaushal.vmsoundbooster.data

import com.kaushal.vmsoundbooster.audio.BalanceMode
import com.kaushal.vmsoundbooster.audio.BoostMath
import com.kaushal.vmsoundbooster.audio.OutputType
import org.json.JSONArray
import org.json.JSONObject

/** "Backup my data": presets, device profiles and settings as UTF-8 JSON. Separate from the app files (project ZIP). */
data class BackupData(
    val settings: AppSettings,
    val presets: List<PresetEntity>,
    val profiles: List<DeviceProfileEntity>,
    val exportedAt: String
)

class BackupException(val reason: Reason) : Exception(reason.name) {
    enum class Reason { NOT_JSON, WRONG_APP, NEWER_VERSION, BAD_PRESET, BAD_PROFILE, NO_PRESETS }
}

object BackupCodec {
    const val APP_ID = "VMSoundBooster"
    const val VERSION = 1
    const val MAX_NAME = 40

    fun encode(d: BackupData): String {
        val s = d.settings
        val settings = JSONObject()
            .put("language", s.language).put("theme", s.theme).put("safetyLimit", s.safetyLimit)
            .put("highAccepted", s.highAccepted).put("restoreOnBoot", s.restoreOnBoot)
            .put("floatingEnabled", s.floatingEnabled).put("floatX", s.floatX).put("floatY", s.floatY)
            .put("compatMode", s.compatMode).put("simpleGainMode", s.simpleGainMode).put("notifyProfileChange", s.notifyProfileChange)
            .put("lastPresetId", s.lastPresetId).put("boostPercent", s.boostPercent).put("balance", s.balance)
            .put("voiceBoost", s.voiceBoost).put("eqLevels", s.eqLevels).put("bassStrength", s.bassStrength)
        val presets = JSONArray()
        d.presets.forEach { p ->
            presets.put(JSONObject().put("id", p.id).put("name", p.name).put("boostPercent", p.boostPercent)
                .put("balance", p.balance).put("voiceBoost", p.voiceBoost).put("eqLevels", p.eqLevels)
                .put("bassStrength", p.bassStrength).put("isDefault", p.isDefault)
                .put("defaultKey", p.defaultKey ?: JSONObject.NULL).put("sortOrder", p.sortOrder))
        }
        val profiles = JSONArray()
        d.profiles.forEach { p ->
            profiles.put(JSONObject().put("outputType", p.outputType).put("enabled", p.enabled)
                .put("presetId", p.presetId ?: JSONObject.NULL).put("boostPercent", p.boostPercent ?: JSONObject.NULL))
        }
        return JSONObject().put("app", APP_ID).put("version", VERSION).put("exportedAt", d.exportedAt)
            .put("settings", settings).put("presets", presets).put("profiles", profiles).toString(2)
    }

    /** Validates everything before anything is replaced. Throws [BackupException] with a reason the UI explains. */
    fun decode(text: String, base: AppSettings = AppSettings()): BackupData {
        val root = try { JSONObject(text) } catch (t: Throwable) { throw BackupException(BackupException.Reason.NOT_JSON) }
        if (root.optString("app") != APP_ID) throw BackupException(BackupException.Reason.WRONG_APP)
        if (root.optInt("version", -1) > VERSION || root.optInt("version", -1) < 1) throw BackupException(BackupException.Reason.NEWER_VERSION)
        val sj = root.optJSONObject("settings") ?: JSONObject()
        val limit = BoostMath.normalizeSafetyLimit(sj.optInt("safetyLimit", BoostMath.DEFAULT_SAFETY_LIMIT))
        val settings = base.copy(
            language = sj.optString("language", base.language).takeIf { it == "hi" || it == "en" } ?: base.language,
            theme = sj.optString("theme", base.theme).takeIf { it in listOf("dark", "light", "system") } ?: base.theme,
            safetyLimit = limit,
            highAccepted = sj.optBoolean("highAccepted", false),
            restoreOnBoot = sj.optBoolean("restoreOnBoot", false),
            floatingEnabled = sj.optBoolean("floatingEnabled", false),
            floatX = sj.optInt("floatX", -1), floatY = sj.optInt("floatY", 300),
            compatMode = sj.optBoolean("compatMode", false),
            simpleGainMode = sj.optBoolean("simpleGainMode", false),
            notifyProfileChange = sj.optBoolean("notifyProfileChange", true),
            lastPresetId = sj.optLong("lastPresetId", 0),
            boostPercent = sj.optInt("boostPercent", 0).coerceIn(0, limit),
            balance = BalanceMode.parse(sj.optString("balance")).name,
            voiceBoost = sj.optBoolean("voiceBoost", false),
            eqLevels = BoostMath.encodeLevels(BoostMath.decodeLevels(sj.optString("eqLevels", ""))),
            bassStrength = sj.optInt("bassStrength", 0).coerceIn(0, 1000),
            enabled = false
        )
        val pa = root.optJSONArray("presets") ?: throw BackupException(BackupException.Reason.NO_PRESETS)
        val presets = (0 until pa.length()).map { i ->
            val o = pa.optJSONObject(i) ?: throw BackupException(BackupException.Reason.BAD_PRESET)
            val name = o.optString("name").trim()
            val boost = o.optInt("boostPercent", -1)
            val bass = o.optInt("bassStrength", -1)
            val key = if (o.isNull("defaultKey")) null else o.optString("defaultKey").ifBlank { null }
            if ((name.isEmpty() && key == null) || name.length > MAX_NAME || boost !in 0..BoostMath.SAFETY_LIMITS.max() || bass !in 0..1000 ||
                BalanceMode.entries.none { it.name == o.optString("balance") }) throw BackupException(BackupException.Reason.BAD_PRESET)
            PresetEntity(
                id = o.optLong("id", 0), name = name, boostPercent = boost, balance = o.optString("balance"),
                voiceBoost = o.optBoolean("voiceBoost", false),
                eqLevels = BoostMath.encodeLevels(BoostMath.decodeLevels(o.optString("eqLevels", ""))),
                bassStrength = bass, isDefault = o.optBoolean("isDefault", false),
                defaultKey = key,
                sortOrder = o.optInt("sortOrder", i)
            )
        }
        if (presets.isEmpty()) throw BackupException(BackupException.Reason.NO_PRESETS)
        if (presets.map { it.id }.filter { it > 0 }.let { it.size != it.toSet().size }) throw BackupException(BackupException.Reason.BAD_PRESET)
        val ids = presets.map { it.id }.toSet()
        val pr = root.optJSONArray("profiles") ?: JSONArray()
        val profiles = (0 until pr.length()).map { i ->
            val o = pr.optJSONObject(i) ?: throw BackupException(BackupException.Reason.BAD_PROFILE)
            val type = OutputType.parse(o.optString("outputType")) ?: throw BackupException(BackupException.Reason.BAD_PROFILE)
            val pid = if (o.isNull("presetId")) null else o.optLong("presetId")
            val bp = if (o.isNull("boostPercent")) null else o.optInt("boostPercent").coerceIn(0, limit)
            DeviceProfileEntity(type.name, o.optBoolean("enabled", false), pid?.takeIf { it in ids }, bp)
        }
        return BackupData(settings, presets, profiles, root.optString("exportedAt"))
    }
}
