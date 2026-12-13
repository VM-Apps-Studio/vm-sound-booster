package com.kaushal.vmsoundbooster

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.appcompat.app.AppCompatDelegate
import com.kaushal.vmsoundbooster.core.BoostController
import com.kaushal.vmsoundbooster.data.SettingsStore
import com.kaushal.vmsoundbooster.service.Notifier

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        applyTheme(SettingsStore.get(this).current.theme)
        BoostController.init(this)
        Notifier.ensureChannels(this)
        BoostController.restoreOnStart(fromBoot = false)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) { started++; notifyForeground() }
            override fun onActivityStopped(activity: Activity) { started--; notifyForeground() }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    private fun notifyForeground() {
        val now = started > 0
        if (now != inForeground) { inForeground = now; foregroundListener?.invoke() }
    }

    companion object {
        private var started = 0
        /** True while any screen of the app is visible (the floating button hides then). */
        @Volatile var inForeground = false; private set
        @Volatile var foregroundListener: (() -> Unit)? = null

        fun applyTheme(theme: String) {
            AppCompatDelegate.setDefaultNightMode(when (theme) {
                "light" -> AppCompatDelegate.MODE_NIGHT_NO
                "system" -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                else -> AppCompatDelegate.MODE_NIGHT_YES
            })
        }
    }
}
