package com.kaushal.vmsoundbooster.ui

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.View
import android.widget.FrameLayout
import android.widget.ScrollView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.kaushal.vmsoundbooster.R
import com.kaushal.vmsoundbooster.core.BoostController

/** Main navigation: Home, Presets, Equalizer, More (which opens every other screen). */
class MainActivity : BaseActivity() {

    interface Page {
        val view: View
        fun onShow() {}
    }

    private val pages = HashMap<Int, Page>()
    private lateinit var container: FrameLayout
    private lateinit var nav: BottomNavigationView
    private var current = TAB_HOME
    private var activeLang = ""
    private var activeAccent = ""
    private var activeAmoled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activeLang = BoostController.current.language
        activeAccent = BoostController.current.accentScheme
        activeAmoled = BoostController.current.amoled
        if (!BoostController.current.setupDone) {
            startActivity(Intent(this, SetupActivity::class.java))
        }
        val root = column()
        val bar = MaterialToolbar(this).apply {
            title = getString(R.string.app_name)
            menu.add(Menu.NONE, 1, Menu.NONE, R.string.screen_settings).apply {
                setIcon(R.drawable.ic_settings); setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS)
            }
            setOnMenuItemClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)); true }
        }
        root.addView(bar, lp())
        container = FrameLayout(this)
        root.addView(container, lp(h = 0, weight = 1f))
        nav = BottomNavigationView(this).apply {
            menu.add(Menu.NONE, TAB_HOME, 0, R.string.tab_home).setIcon(R.drawable.ic_home)
            menu.add(Menu.NONE, TAB_PRESETS, 1, R.string.tab_presets).setIcon(R.drawable.ic_presets)
            menu.add(Menu.NONE, TAB_EQ, 2, R.string.tab_eq).setIcon(R.drawable.ic_eq)
            menu.add(Menu.NONE, TAB_MORE, 3, R.string.tab_more).setIcon(R.drawable.ic_more)
            labelVisibilityMode = BottomNavigationView.LABEL_VISIBILITY_LABELED
            setBackgroundColor(color(com.google.android.material.R.attr.colorSurfaceContainer))
            itemActiveIndicatorColor = android.content.res.ColorStateList.valueOf(color(com.google.android.material.R.attr.colorPrimaryContainer))
            // Listener only switches panes (never sets selectedItemId again -> no loop).
            setOnItemSelectedListener { showPane(it.itemId); true }
        }
        root.addView(nav, lp())
        setContentView(root)
        current = savedInstanceState?.getInt("tab", TAB_HOME) ?: intent.getIntExtra(EXTRA_TAB, TAB_HOME)
        nav.selectedItemId = current
        showPane(current)
    }

    fun selectTab(id: Int) { if (nav.selectedItemId != id) nav.selectedItemId = id }

    private fun showPane(id: Int) {
        current = id
        val page = pages.getOrPut(id) {
            when (id) {
                TAB_PRESETS -> PresetsPage(this)
                TAB_EQ -> EqPage(this)
                TAB_MORE -> MorePage(this)
                else -> HomePage(this)
            }.also { p ->
                val sv = ScrollView(this).apply { isFillViewport = true; addView(p.view) }
                sv.tag = id
                container.addView(sv, FrameLayout.LayoutParams(MATCH, MATCH))
            }
        }
        for (i in 0 until container.childCount) {
            val c = container.getChildAt(i)
            c.visibility = if (c.tag == id) View.VISIBLE else View.GONE
        }
        page.onShow()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", current)
    }

    override fun onResume() {
        super.onResume()
        val s = BoostController.current
        if (s.language != activeLang || s.accentScheme != activeAccent || s.amoled != activeAmoled) {
            intent.putExtra(EXTRA_TAB, current)
            recreateSilently()
            return
        }
        pages[current]?.onShow()
    }

    companion object {
        const val TAB_HOME = 1001
        const val TAB_PRESETS = 1002
        const val TAB_EQ = 1003
        const val TAB_MORE = 1004
        const val EXTRA_TAB = "tab"
    }
}
