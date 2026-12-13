package com.kaushal.vmsoundbooster.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.sin

/** Result of the self-test. Only facts measured on this phone; the screen turns them into simple words. */
data class DiagResult(
    val sdk: Int,
    val toneChain: EffectChain.Report?,
    val tonePlayed: Boolean,
    val globalTest: EffectChain.Report?,
    val globalAlreadyActive: Boolean,
    val perAppSessions: Int,
    val perAppPackages: List<String>,
    val broadcastsSeen: Int,
    val activePlaybacks: Int,
    val captureSupported: Boolean,
    val captureRunning: Boolean,
    val recordPermission: Boolean,
    val eq: EqInfo,
    val activeMethod: ActiveMethod,
    val mediaVolume: Int,
    val mediaMax: Int
)

object Diagnostics {

    /** Plays a 1.2 s quiet test tone through our own AudioTrack with the full effect chain attached. */
    suspend fun run(context: Context): DiagResult = withContext(Dispatchers.Default) {
        val am = context.getSystemService(AudioManager::class.java)
        var toneReport: EffectChain.Report? = null
        var played = false
        try {
            val rate = 44_100
            val samples = (rate * 1.2).toInt()
            val data = ShortArray(samples) { i ->
                val env = minOf(1.0, i / 2000.0, (samples - i) / 2000.0)
                (sin(2 * PI * 440 * i / rate) * 3000 * env).toInt().toShort()
            }
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(samples * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track.write(data, 0, samples)
            val chain = EffectChain(track.audioSessionId)
            toneReport = chain.create()
            val p = AudioEngine.currentParams()
            chain.applyGain(BoostMath.gainMb(p.boostPercent.coerceAtMost(30)), p.balance)
            track.play()
            played = track.playState == AudioTrack.PLAYSTATE_PLAYING
            delay(1300)
            track.stop(); track.release(); chain.release()
        } catch (t: Throwable) { played = false }

        val st = AudioEngine.status.value
        val globalTest = if (st.globalAttached) null else try {
            val g = EffectChain(0); val r = g.create(); g.release(); r
        } catch (t: Throwable) { null }

        val record = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        DiagResult(
            sdk = Build.VERSION.SDK_INT,
            toneChain = toneReport, tonePlayed = played,
            globalTest = globalTest, globalAlreadyActive = st.globalAttached,
            perAppSessions = st.appSessions, perAppPackages = st.appPackages,
            broadcastsSeen = AudioEngine.broadcastsSeen,
            activePlaybacks = try { am.activePlaybackConfigurations.size } catch (t: Throwable) { 0 },
            captureSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q,
            captureRunning = st.captureRunning,
            recordPermission = record,
            eq = AudioEngine.eqInfo(context),
            activeMethod = st.method,
            mediaVolume = am.getStreamVolume(AudioManager.STREAM_MUSIC),
            mediaMax = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        )
    }

    /** System volume helper (last resort): sets media volume to the phone's normal maximum. NOT a boost beyond it. */
    fun setMediaVolumeMax(context: Context) {
        val am = context.getSystemService(AudioManager::class.java)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC), AudioManager.FLAG_SHOW_UI)
    }
}
