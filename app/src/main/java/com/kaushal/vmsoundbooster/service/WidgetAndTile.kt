package com.kaushal.vmsoundbooster.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.kaushal.vmsoundbooster.R
import com.kaushal.vmsoundbooster.audio.AudioEngine
import com.kaushal.vmsoundbooster.core.BoostController
import com.kaushal.vmsoundbooster.ui.MainActivity
import com.kaushal.vmsoundbooster.util.Lang

/** Home screen widget: ON/OFF, current boost %, and +/- that work without opening the app. */
class BoostWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        BoostController.init(context)
        update(context, appWidgetManager, appWidgetIds)
    }

    companion object {
        fun update(context: Context, mgr: AppWidgetManager, ids: IntArray) {
            val c = Lang.wrap(context)
            val s = BoostController.current
            val st = AudioEngine.status.value
            val v = RemoteViews(context.packageName, R.layout.widget_boost)
            v.setTextViewText(R.id.w_title, c.getString(R.string.app_name))
            v.setTextViewText(R.id.w_percent, c.getString(R.string.percent_fmt, s.boostPercent))
            v.setTextViewText(R.id.w_state, when {
                !s.enabled -> c.getString(R.string.state_off)
                st.appliedPercent > 0 || s.boostPercent == 0 -> c.getString(R.string.state_on)
                else -> c.getString(R.string.state_on_not_applied)
            })
            v.setTextViewText(R.id.w_toggle, c.getString(if (s.enabled) R.string.btn_turn_off else R.string.btn_turn_on))
            v.setContentDescription(R.id.w_minus, c.getString(R.string.cd_boost_down))
            v.setContentDescription(R.id.w_plus, c.getString(R.string.cd_boost_up))
            v.setOnClickPendingIntent(R.id.w_toggle, Notifier.servicePending(context, BoostService.ACTION_TOGGLE, 21))
            v.setOnClickPendingIntent(R.id.w_minus, Notifier.servicePending(context, BoostService.ACTION_MINUS, 22))
            v.setOnClickPendingIntent(R.id.w_plus, Notifier.servicePending(context, BoostService.ACTION_PLUS, 23))
            v.setOnClickPendingIntent(R.id.w_title, Notifier.openAppPending(context))
            mgr.updateAppWidget(ids, v)
        }
    }
}

/** Quick Settings tile: toggles boost and shows the real state. */
class BoostTileService : TileService() {
    override fun onCreate() { super.onCreate(); BoostController.init(this) }

    override fun onStartListening() { super.onStartListening(); render() }

    private fun render() {
        val tile = qsTile ?: return
        val c = Lang.wrap(this)
        val s = BoostController.current
        tile.state = if (s.enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = c.getString(R.string.tile_label)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_stat_boost)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (s.enabled) c.getString(R.string.percent_fmt, s.boostPercent) else c.getString(R.string.state_off)
        }
        tile.contentDescription = c.getString(if (s.enabled) R.string.tile_cd_on else R.string.tile_cd_off)
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val s = BoostController.current
        var toggled = true
        if (s.enabled) {
            BoostController.setEnabled(false)
        } else {
            try {
                ContextCompat.startForegroundService(this, Intent(this, BoostService::class.java).setAction(BoostService.ACTION_ON))
            } catch (t: Throwable) {
                toggled = false
                // Some Android versions refuse a background start from the tile: open the app instead (honest fallback).
                val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (Build.VERSION.SDK_INT >= 34) {
                    startActivityAndCollapse(PendingIntent.getActivity(this, 5, i, PendingIntent.FLAG_IMMUTABLE))
                } else {
                    @Suppress("DEPRECATION") startActivityAndCollapse(i)
                }
            }
        }
        if (toggled) {
            // Show the new state at once; the real state follows via requestListeningState.
            qsTile?.let { it.state = if (s.enabled) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE; it.updateTile() }
        }
    }
}
