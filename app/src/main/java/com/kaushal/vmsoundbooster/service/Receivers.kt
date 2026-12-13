package com.kaushal.vmsoundbooster.service

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.service.quicksettings.TileService
import com.kaushal.vmsoundbooster.audio.AudioEngine
import com.kaushal.vmsoundbooster.core.BoostController

/** Method 2: apps that announce their audio session get the same effect chain while they play. */
class AudioSessionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        BoostController.init(context)
        // BoostService already registers a dynamic receiver while running; skip duplicate manifest delivery.
        if (BoostService.instance != null) return
        handle(intent)
    }

    companion object {
        fun handle(intent: Intent) {
            val session = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, AudioEffect.ERROR_BAD_VALUE)
            if (session <= 0) return
            val pkg = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME)
            when (intent.action) {
                AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> AudioEngine.onAppSessionOpened(session, pkg)
                AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> AudioEngine.onAppSessionClosed(session)
            }
        }
    }
}

/** "Restore boost after restart" (default OFF). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != "android.intent.action.QUICKBOOT_POWERON") return
        BoostController.init(context)
        val pending = goAsync()
        BoostController.restoreOnStart(fromBoot = true).invokeOnCompletion { pending.finish() }
    }
}

/** Keeps every outside surface in sync with the real state. */
object SurfaceUpdater {
    fun refreshAll(context: Context) {
        BoostService.instance?.refresh()
        try {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, BoostWidgetProvider::class.java))
            if (ids.isNotEmpty()) BoostWidgetProvider.update(context, mgr, ids)
        } catch (_: Throwable) {}
        try { TileService.requestListeningState(context, ComponentName(context, BoostTileService::class.java)) } catch (_: Throwable) {}
    }
}
