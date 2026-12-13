package com.kaushal.vmsoundbooster

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.kaushal.vmsoundbooster.audio.BalanceMode
import com.kaushal.vmsoundbooster.audio.BoostParams
import com.kaushal.vmsoundbooster.audio.OutputType
import com.kaushal.vmsoundbooster.data.BackupCodec
import com.kaushal.vmsoundbooster.data.BackupException
import com.kaushal.vmsoundbooster.data.Repository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Room + DataStore + backup, on a real (Robolectric) Android context. One flow so singletons stay consistent. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DataTest {

    @Test fun fullDataFlow() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val repo = Repository.get(ctx)

        // First run: Hindi, dark, boost off, 5 default presets, 4 output profiles.
        repo.seedIfEmpty(); repo.seedIfEmpty()
        val s0 = repo.settings.current
        assertEquals("hi", s0.language); assertEquals("dark", s0.theme); assertEquals(false, s0.enabled)
        assertEquals(100, s0.safetyLimit); assertEquals(false, s0.setupDone); assertEquals(false, s0.restoreOnBoot)
        val presets = repo.db.presets().all()
        assertEquals(listOf("normal", "music", "video", "call", "night"), presets.map { it.defaultKey })
        assertEquals(0, presets.first().boostPercent)
        assertEquals(4, repo.db.profiles().all().size)

        // Create / validate / edit / duplicate / delete
        assertEquals(Repository.NameCheck.EMPTY, repo.checkName("  "))
        assertEquals(Repository.NameCheck.TOO_LONG, repo.checkName("x".repeat(41)))
        val id = repo.createPreset("Movie", BoostParams(boostPercent = 45, balance = BalanceMode.STRONG, voiceBoost = true, eqLevelsMb = listOf(100, 0, -100), bassStrength = 200))
        assertEquals(Repository.NameCheck.DUPLICATE, repo.checkName("movie"))
        assertEquals(Repository.NameCheck.OK, repo.checkName("Movie", exceptId = id))
        val movie = repo.db.presets().byId(id)!!
        repo.updatePreset(movie.copy(boostPercent = 50))
        assertEquals(50, repo.db.presets().byId(id)!!.boostPercent)
        assertEquals(6, repo.db.presets().all().size) // edit updated the same record
        val dup = repo.duplicate(movie, "Movie 2")
        assertEquals(7, repo.db.presets().all().size)
        repo.saveProfile(repo.profileFor(OutputType.BLUETOOTH)!!.copy(enabled = true, presetId = dup))
        repo.deletePreset(dup)
        assertNull(repo.profileFor(OutputType.BLUETOOTH)!!.presetId) // profile no longer points at a deleted preset

        // Settings survive (persisted) and backup round trip
        repo.settings.update { it.copy(boostPercent = 33, language = "en", restoreOnBoot = true, lastPresetId = id) }
        repo.saveProfile(repo.profileFor(OutputType.WIRED)!!.copy(enabled = true, boostPercent = 25))
        val json = repo.exportJson()
        assertTrue(json.contains("\"app\": \"VMSoundBooster\""))
        val decoded = BackupCodec.decode(json)
        assertEquals(6, decoded.presets.size)
        assertEquals(4, decoded.profiles.size)
        assertEquals(33, decoded.settings.boostPercent)

        repo.eraseAll()
        assertEquals(5, repo.db.presets().all().size)
        assertEquals("hi", repo.settings.current.language)
        assertEquals(false, repo.settings.current.setupDone)

        repo.restore(decoded)
        val after = repo.db.presets().all()
        assertEquals(6, after.size)
        assertEquals(50, after.first { it.name == "Movie" }.boostPercent)
        assertEquals(25, repo.profileFor(OutputType.WIRED)!!.boostPercent)
        assertEquals("en", repo.settings.current.language)
        assertEquals(33, repo.settings.current.boostPercent)
        assertEquals(id, repo.settings.current.lastPresetId)
    }

    @Test fun backupValidation() {
        fun reason(text: String): BackupException.Reason? = try { BackupCodec.decode(text); null } catch (e: BackupException) { e.reason }
        assertEquals(BackupException.Reason.NOT_JSON, reason("not json"))
        assertEquals(BackupException.Reason.WRONG_APP, reason("{\"app\":\"Other\",\"version\":1}"))
        assertEquals(BackupException.Reason.NEWER_VERSION, reason("{\"app\":\"VMSoundBooster\",\"version\":9}"))
        assertEquals(BackupException.Reason.NO_PRESETS, reason("{\"app\":\"VMSoundBooster\",\"version\":1,\"presets\":[]}"))
        assertEquals(BackupException.Reason.BAD_PRESET, reason("{\"app\":\"VMSoundBooster\",\"version\":1,\"presets\":[{\"name\":\"A\",\"boostPercent\":999,\"balance\":\"BALANCED\",\"bassStrength\":0}]}"))
        assertEquals(BackupException.Reason.BAD_PROFILE, reason("{\"app\":\"VMSoundBooster\",\"version\":1,\"presets\":[{\"id\":1,\"name\":\"A\",\"boostPercent\":10,\"balance\":\"BALANCED\",\"bassStrength\":0}],\"profiles\":[{\"outputType\":\"TV\"}]}"))
        // A profile pointing at a missing preset is kept without the preset; boost above the limit is clamped.
        val ok = BackupCodec.decode("{\"app\":\"VMSoundBooster\",\"version\":1,\"settings\":{\"safetyLimit\":100,\"boostPercent\":180},\"presets\":[{\"id\":1,\"name\":\"A\",\"boostPercent\":10,\"balance\":\"BALANCED\",\"bassStrength\":0}],\"profiles\":[{\"outputType\":\"USB\",\"enabled\":true,\"presetId\":77}]}")
        assertNull(ok.profiles.single().presetId)
        assertEquals(100, ok.settings.boostPercent)
        assertEquals(false, ok.settings.enabled)
        try { BackupCodec.decode("{}"); fail() } catch (e: BackupException) {}
    }
}
