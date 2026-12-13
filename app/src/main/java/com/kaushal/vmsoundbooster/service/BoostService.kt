package com.kaushal.vmsoundbooster.service

import android.Manifest
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.kaushal.vmsoundbooster.App
import com.kaushal.vmsoundbooster.audio.AudioEngine
import com.kaushal.vmsoundbooster.audio.CaptureBooster
import com.kaushal.vmsoundbooster.audio.OutputDevices
import com.kaushal.vmsoundbooster.core.BoostController

/**
 * Lightweight foreground service: keeps the effects alive while boost is ON, shows the notification controls,
 * hosts the floating button, listens for output-device changes and app audio sessions. No wake lock, no polling.
 */
class BoostService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private var overlay: OverlayBubble? = null
    private var capturing = false
    private var capture: CaptureBooster? = null
    private var modeListener: Any? = null

    private val sessionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = AudioSessionReceiver.handle(intent)
    }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = checkOutput(false)
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = checkOutput(false)
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        startForegroundCompat()
        val filter = IntentFilter().apply {
            addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        }
        ContextCompat.registerReceiver(this, sessionReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        val am = getSystemService(AudioManager::class.java)
        am.registerAudioDeviceCallback(deviceCallback, main)
        checkOutput(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val l = AudioManager.OnModeChangedListener { mode -> BoostController.onCallStateChanged(mode) }
            am.addOnModeChangedListener(mainExecutor, l)
            modeListener = l
        }
        App.foregroundListener = { main.post { updateOverlay() } }
        updateOverlay()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()
        when (intent?.action) {
            ACTION_TOGGLE -> BoostController.toggle()
            ACTION_PLUS -> BoostController.step(+STEP_NOTIF)
            ACTION_MINUS -> BoostController.step(-STEP_NOTIF)
            ACTION_RESET -> BoostController.resetToNormal()
            ACTION_EXIT -> BoostController.exitApp()
            ACTION_ON -> BoostController.setEnabled(true)
            ACTION_START_CAPTURE -> main.post { reconcileCapture() }
            else -> {
                if (!BoostController.needsService()) {
                    main.post { if (!BoostController.needsService()) stopSelfNow() }
                } else {
                    refresh()
                }
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (BoostController.needsService()) {
            startForegroundCompat()
            refresh()
        } else {
            stopSelfNow()
        }
        super.onTaskRemoved(rootIntent)
    }

    private fun startForegroundCompat() {
        val n = Notifier.buildStatus(this)
        val type = when {
            Build.VERSION.SDK_INT >= 34 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                (if (capturing) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> if (capturing) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
            else -> 0
        }
        try { ServiceCompat.startForeground(this, Notifier.ID_STATUS, n, type) }
        catch (t: Throwable) { Log.w(TAG, "startForeground failed: $t") }
    }

    /** Re-draw the notification and the floating panel, and reconcile capture when needed. */
    fun refresh() {
        main.post {
            if (instance !== this) return@post
            try {
                getSystemService(android.app.NotificationManager::class.java).notify(Notifier.ID_STATUS, Notifier.buildStatus(this))
            } catch (_: Throwable) {}
            overlay?.refresh()
            if (BoostController.current.compatMode || capture != null) {
                reconcileCapture()
            }
        }
    }

    fun onFloatingChanged() = main.post { updateOverlay() }
    fun onCompatChanged() = main.post { reconcileCapture() }

    private fun updateOverlay() {
        val s = BoostController.current
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)
        // Hidden while the app itself is open (its own screens have the full controls).
        val show = s.floatingEnabled && allowed && !App.inForeground
        if (show) {
            if (overlay == null) overlay = OverlayBubble(this).also { it.show() } else overlay?.refresh()
        } else {
            overlay?.hide(); overlay = null
        }
    }

    private fun checkOutput(initial: Boolean) {
        val am = getSystemService(AudioManager::class.java)
        val types = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }
        BoostController.onOutputChanged(OutputDevices.pickActive(types), initial)
    }

    // ---------------- compatibility mode (playback capture) ----------------

    private fun reconcileCapture() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val s = BoostController.current
        val data = BoostController.projectionData
        val recordOk = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val should = s.enabled && s.compatMode && recordOk
        if (should && capture == null && data != null) {
            capturing = true
            startForegroundCompat() // must declare mediaProjection type before getMediaProjection
            try {
                val mpm = getSystemService(MediaProjectionManager::class.java)
                val proj = mpm.getMediaProjection(BoostController.projectionResultCode, data)
                BoostController.projectionData = null // a consent token works only once
                if (proj == null) { capturing = false; startForegroundCompat(); return }
                proj.registerCallback(object : MediaProjection.Callback() {
                    override fun onStop() { main.post { stopCapture() } }
                }, main)
                val booster = CaptureBooster(proj, Process.myUid())
                if (booster.start { session -> AudioEngine.attachOwn(session) }) {
                    capture = booster
                    AudioEngine.setCapture(booster)
                } else {
                    capturing = false; startForegroundCompat()
                }
            } catch (t: Throwable) {
                Log.w(TAG, "capture failed", t)
                capturing = false; startForegroundCompat()
            }
        } else if (!should && capture != null) {
            stopCapture()
        }
    }

    private fun stopCapture() {
        val c = capture ?: return
        capture = null
        AudioEngine.detachOwn(c.sessionId)
        AudioEngine.setCapture(null) // stops the booster and the projection
        capturing = false
        startForegroundCompat()
    }

    fun stopSelfNow() {
        main.post {
            if (BoostController.needsService()) return@post
            stopCapture()
            overlay?.hide(); overlay = null
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        App.foregroundListener = null
        try { unregisterReceiver(sessionReceiver) } catch (_: Throwable) {}
        val am = getSystemService(AudioManager::class.java)
        try { am.unregisterAudioDeviceCallback(deviceCallback) } catch (_: Throwable) {}
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (modeListener as? AudioManager.OnModeChangedListener)?.let { try { am.removeOnModeChangedListener(it) } catch (_: Throwable) {} }
        }
        stopCapture()
        overlay?.hide(); overlay = null
        SurfaceUpdater.refreshAll(applicationContext)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "VMSB.Service"
        const val STEP_NOTIF = 5
        const val ACTION_TOGGLE = "com.kaushal.vmsoundbooster.TOGGLE"
        const val ACTION_ON = "com.kaushal.vmsoundbooster.ON"
        const val ACTION_PLUS = "com.kaushal.vmsoundbooster.PLUS"
        const val ACTION_MINUS = "com.kaushal.vmsoundbooster.MINUS"
        const val ACTION_RESET = "com.kaushal.vmsoundbooster.RESET"
        const val ACTION_EXIT = "com.kaushal.vmsoundbooster.EXIT"
        const val ACTION_REFRESH = "com.kaushal.vmsoundbooster.REFRESH"
        const val ACTION_START_CAPTURE = "com.kaushal.vmsoundbooster.START_CAPTURE"
        @Volatile var instance: BoostService? = null; private set
    }
}
