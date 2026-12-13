package com.kaushal.vmsoundbooster.audio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Process
import android.util.Log
import androidx.annotation.RequiresApi

/**
 * Compatibility mode (Android 10+). Captures the audio other apps allow to be captured (media, games, unknown),
 * and plays it back through our own AudioTrack whose session carries the same boost chain.
 * Nothing is written to storage; the audio only passes through memory in small buffers.
 * Note: the original app keeps playing too, so the result is original + boosted copy (small delay possible).
 */
@RequiresApi(Build.VERSION_CODES.Q)
class CaptureBooster(private val projection: MediaProjection, private val myUid: Int) {

    @Volatile var isRunning = false; private set
    @Volatile var error: String? = null; private set
    private var thread: Thread? = null
    private var record: AudioRecord? = null
    private var track: AudioTrack? = null

    @SuppressLint("MissingPermission") // RECORD_AUDIO is checked by the caller before starting.
    fun start(onSession: (Int) -> Unit): Boolean {
        return try {
            val rate = 48_000
            val chIn = AudioFormat.CHANNEL_IN_STEREO
            val fmt = AudioFormat.ENCODING_PCM_16BIT
            val config = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .excludeUid(myUid) // never capture our own output (prevents a feedback loop)
                .build()
            val minIn = AudioRecord.getMinBufferSize(rate, chIn, fmt).coerceAtLeast(4096)
            val rec = AudioRecord.Builder()
                .setAudioFormat(AudioFormat.Builder().setEncoding(fmt).setSampleRate(rate).setChannelMask(chIn).build())
                .setBufferSizeInBytes(minIn * 2)
                .setAudioPlaybackCaptureConfig(config)
                .build()
            val minOut = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, fmt).coerceAtLeast(4096)
            val tr = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(fmt).setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(minOut * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()
            record = rec; track = tr
            onSession(tr.audioSessionId)
            rec.startRecording(); tr.play()
            isRunning = true
            thread = Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                val buf = ShortArray(minIn / 2)
                try {
                    while (isRunning) {
                        val n = rec.read(buf, 0, buf.size)
                        if (n > 0) tr.write(buf, 0, n) else if (n < 0) { error = "read $n"; break }
                    }
                } finally {
                    isRunning = false
                    AudioEngine.refreshStatus()
                }
            }, "vmsb-capture").also { it.start() }
            true
        } catch (t: Throwable) {
            Log.w("VMSB.Capture", "start failed", t)
            error = t.javaClass.simpleName + ": " + (t.message ?: "")
            stop(); false
        }
    }

    val sessionId: Int get() = track?.audioSessionId ?: 0

    fun stop() {
        isRunning = false
        try { thread?.join(300) } catch (_: Throwable) {}
        thread = null
        try { record?.stop() } catch (_: Throwable) {}
        try { record?.release() } catch (_: Throwable) {}
        try { track?.stop() } catch (_: Throwable) {}
        try { track?.release() } catch (_: Throwable) {}
        record = null; track = null
        try { projection.stop() } catch (_: Throwable) {}
    }
}
