package com.kaushal.vmsoundbooster.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.kaushal.vmsoundbooster.R
import com.kaushal.vmsoundbooster.audio.ActiveMethod
import com.kaushal.vmsoundbooster.audio.AudioEngine
import com.kaushal.vmsoundbooster.core.BoostController
import com.kaushal.vmsoundbooster.ui.MainActivity
import com.kaushal.vmsoundbooster.util.Lang

object Notifier {
    const val CH_STATUS = "boost_status"
    const val CH_EVENTS = "boost_events"
    const val ID_STATUS = 101
    private const val ID_EVENT = 202

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val c = Lang.wrap(context)
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_STATUS, c.getString(R.string.channel_status), NotificationManager.IMPORTANCE_LOW).apply {
            setShowBadge(false); setSound(null, null); enableVibration(false)
        })
        nm.createNotificationChannel(NotificationChannel(CH_EVENTS, c.getString(R.string.channel_events), NotificationManager.IMPORTANCE_DEFAULT).apply {
            setShowBadge(false); setSound(null, null)
        })
    }

    fun canPost(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun servicePending(context: Context, action: String, req: Int): PendingIntent {
        val i = Intent(context, BoostService::class.java).setAction(action)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) PendingIntent.getForegroundService(context, req, i, flags)
        else PendingIntent.getService(context, req, i, flags)
    }

    fun openAppPending(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 1, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** One-line status, honest about what is really applied. */
    fun statusLine(c: Context): String {
        val s = BoostController.current
        val st = AudioEngine.status.value
        if (!s.enabled) return c.getString(R.string.status_off)
        val method = Lang.method(c, st.method)
        return if (st.appliedPercent > 0 || s.boostPercent == 0) c.getString(R.string.notif_line_on, st.appliedPercent, method)
        else c.getString(R.string.notif_line_not_applied, method)
    }

    fun buildStatus(context: Context): Notification {
        ensureChannels(context)
        val c = Lang.wrap(context)
        val s = BoostController.current
        val preset = Lang.presetName(c, BoostController.activePreset.value)
        val title = if (s.enabled) c.getString(R.string.notif_title_on, s.boostPercent, preset) else c.getString(R.string.notif_title_off, preset)
        val line = statusLine(c)

        fun views(big: Boolean): RemoteViews = RemoteViews(context.packageName, if (big) R.layout.notif_big else R.layout.notif_small).apply {
            setTextViewText(R.id.n_title, title)
            setTextViewText(R.id.n_line, line)
            if (big) {
                setTextViewText(R.id.n_minus, c.getString(R.string.btn_minus_short))
                setTextViewText(R.id.n_plus, c.getString(R.string.btn_plus_short))
                setTextViewText(R.id.n_toggle, c.getString(if (s.enabled) R.string.btn_turn_off else R.string.btn_turn_on))
                setTextViewText(R.id.n_reset, c.getString(R.string.btn_reset_short))
                setTextViewText(R.id.n_exit, c.getString(R.string.btn_exit_short))
                setContentDescription(R.id.n_minus, c.getString(R.string.cd_boost_down))
                setContentDescription(R.id.n_plus, c.getString(R.string.cd_boost_up))
                setContentDescription(R.id.n_exit, c.getString(R.string.cd_exit_app))
                setOnClickPendingIntent(R.id.n_minus, servicePending(context, BoostService.ACTION_MINUS, 11))
                setOnClickPendingIntent(R.id.n_plus, servicePending(context, BoostService.ACTION_PLUS, 12))
                setOnClickPendingIntent(R.id.n_toggle, servicePending(context, BoostService.ACTION_TOGGLE, 13))
                setOnClickPendingIntent(R.id.n_reset, servicePending(context, BoostService.ACTION_RESET, 14))
                setOnClickPendingIntent(R.id.n_exit, servicePending(context, BoostService.ACTION_EXIT, 15))
                val remaining = BoostController.timerRemainingMs()
                if (remaining > 0) {
                    setViewVisibility(R.id.n_timer, View.VISIBLE)
                    setChronometer(R.id.n_timer, SystemClock.elapsedRealtime() + remaining, null, true)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) setChronometerCountDown(R.id.n_timer, true)
                } else setViewVisibility(R.id.n_timer, View.GONE)
            }
        }

        val b = NotificationCompat.Builder(context, CH_STATUS)
            .setSmallIcon(R.drawable.ic_stat_boost)
            .setContentTitle(title)
            .setContentText(line)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppPending(context))
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(views(false))
            .setCustomBigContentView(views(true))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        val remaining = BoostController.timerRemainingMs()
        if (remaining > 0) {
            b.setWhen(System.currentTimeMillis() + remaining).setUsesChronometer(true).setShowWhen(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) b.setChronometerCountDown(true)
        } else b.setShowWhen(false)
        return b.build()
    }

    /** Short message (profile applied, timer finished). */
    fun event(context: Context, text: String) {
        if (!canPost(context)) return
        ensureChannels(context)
        val c = Lang.wrap(context)
        val n = NotificationCompat.Builder(context, CH_EVENTS)
            .setSmallIcon(R.drawable.ic_stat_boost)
            .setContentTitle(c.getString(R.string.app_name))
            .setContentText(text)
            .setAutoCancel(true)
            .setTimeoutAfter(8000)
            .setContentIntent(openAppPending(context))
            .build()
        try { NotificationManagerCompat.from(context).notify(ID_EVENT, n) } catch (_: SecurityException) {}
    }

}
