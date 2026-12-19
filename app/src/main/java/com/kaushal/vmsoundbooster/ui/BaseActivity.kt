package com.kaushal.vmsoundbooster.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.appbar.MaterialToolbar
import com.kaushal.vmsoundbooster.R
import com.kaushal.vmsoundbooster.core.BoostController
import com.kaushal.vmsoundbooster.service.BoostService
import com.kaushal.vmsoundbooster.util.Lang
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** Every screen: in-app language, toolbar with a real back button, permission helpers, compatibility-mode flow. */
abstract class BaseActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Lang.wrap(newBase))

    private var permCallback: ((Boolean) -> Unit)? = null
    private lateinit var permLauncher: ActivityResultLauncher<String>
    private lateinit var projectionLauncher: ActivityResultLauncher<Intent>
    protected var pageScroll: ScrollView? = null
    private var savedScrollY: Int = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeEngine.apply(this)
        super.onCreate(savedInstanceState)
        savedScrollY = savedInstanceState?.getInt("vmsb_scroll_y", 0) ?: intent.getIntExtra("vmsb_scroll_y", 0)
        permLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            permCallback?.invoke(ok); permCallback = null
        }
        projectionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            if (r.resultCode == Activity.RESULT_OK && r.data != null) {
                BoostController.projectionResultCode = r.resultCode
                BoostController.projectionData = r.data
                BoostController.setCompat(true)
                ContextCompat.startForegroundService(this, Intent(this, BoostService::class.java).setAction(BoostService.ACTION_START_CAPTURE))
            } else {
                info(getString(R.string.compat_title), getString(R.string.compat_denied))
            }
        }
    }

    /** Screen with a toolbar (back arrow) and scrolling content. Returns the content column. */
    protected fun setScreen(title: String, showBack: Boolean = true): LinearLayout {
        val root = column()
        val bar = MaterialToolbar(this).apply {
            this.title = title
            if (showBack) {
                setNavigationIcon(R.drawable.ic_back)
                navigationContentDescription = getString(R.string.cd_back)
                setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
            }
        }
        root.addView(bar, lp())
        val content = column(16, 8)
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(content) }
        pageScroll = scroll
        if (savedScrollY > 0) { scroll.post { scroll.scrollTo(0, savedScrollY) } }
        root.addView(scroll, lp(h = 0, weight = 1f))
        setContentView(root)
        return content
    }

    fun <T> Flow<T>.collectOnStart(block: suspend (T) -> Unit) {
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { collect { block(it) } } }
    }

    fun requestPermission(permission: String, cb: (Boolean) -> Unit) {
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) { cb(true); return }
        permCallback = cb
        permLauncher.launch(permission)
    }

    fun requestNotifications(cb: (Boolean) -> Unit = {}) {
        if (Build.VERSION.SDK_INT >= 33) requestPermission(Manifest.permission.POST_NOTIFICATIONS, cb) else cb(true)
    }

    fun openOverlaySettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
            catch (t: Throwable) { openAppSettings() }
        }
    }

    fun canOverlay(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)

    fun openBatterySettings() {
        try { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } catch (t: Throwable) { openAppSettings() }
    }

    fun openAppSettings() {
        try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) } catch (_: Throwable) {}
    }

    fun openNotificationSettings() {
        try {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        } catch (t: Throwable) { openAppSettings() }
    }

    /** Compatibility mode: explain first, then the audio-capture permission, then Android's screen-capture consent. */
    fun startCompatFlow() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            info(getString(R.string.compat_title), getString(R.string.compat_unsupported)); return
        }
        confirm(getString(R.string.compat_title), getString(R.string.compat_explain), getString(R.string.compat_continue)) {
            requestPermission(Manifest.permission.RECORD_AUDIO) { ok ->
                if (!ok) { info(getString(R.string.compat_title), getString(R.string.compat_record_denied)); return@requestPermission }
                requestNotifications {
                    val mpm = getSystemService(MediaProjectionManager::class.java)
                    val intent = if (Build.VERSION.SDK_INT >= 34) mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                    else mpm.createScreenCaptureIntent()
                    try { projectionLauncher.launch(intent) } catch (t: Throwable) {
                        info(getString(R.string.compat_title), getString(R.string.compat_unsupported))
                    }
                }
            }
        }
    }

    fun turnCompatOff() = BoostController.setCompat(false)

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pageScroll?.let { outState.putInt("vmsb_scroll_y", it.scrollY) }
    }

    /** Recreate this screen in place with ZERO horizontal slide animation and preserved scroll position. */
    fun recreateSilently() {
        val sy = pageScroll?.scrollY ?: 0
        val next = Intent(intent).apply {
            setClass(this@BaseActivity, this@BaseActivity::class.java)
            addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
            putExtra("vmsb_scroll_y", sy)
        }
        startActivity(next)
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    fun View.gone(g: Boolean) { visibility = if (g) View.GONE else View.VISIBLE }
}
