package com.kaushal.vmsoundbooster.ui

import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.lifecycleScope
import com.kaushal.vmsoundbooster.R
import com.kaushal.vmsoundbooster.core.BoostController
import kotlinx.coroutines.launch

/** First-run guide in 5 simple steps; each has Allow and Skip. Can be reopened from Settings. */
class SetupActivity : BaseActivity() {
    private var step = 0
    private lateinit var counter: TextView
    private lateinit var heading: TextView
    private lateinit var body: TextView
    private lateinit var allow: com.google.android.material.button.MaterialButton
    private lateinit var skip: com.google.android.material.button.MaterialButton

    private data class Step(val title: Int, val body: Int, val allow: Int, val action: (SetupActivity, () -> Unit) -> Unit)

    private val steps = listOf(
        Step(R.string.setup1_title, R.string.setup1_body, R.string.btn_next) { _, done -> done() },
        Step(R.string.setup2_title, R.string.setup2_body, R.string.setup2_allow) { _, done -> done() },
        Step(R.string.setup3_title, R.string.setup3_body, R.string.btn_allow) { a, done -> a.requestNotifications { done() } },
        Step(R.string.setup4_title, R.string.setup4_body, R.string.btn_allow) { a, done -> a.openOverlaySettings(); done() },
        Step(R.string.setup5_title, R.string.setup5_body, R.string.btn_battery) { a, done -> a.openBatterySettings(); done() }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        step = savedInstanceState?.getInt("step") ?: 0
        val col = setScreen(getString(R.string.screen_setup), showBack = BoostController.current.setupDone)
        col.gravity = Gravity.CENTER_HORIZONTAL
        counter = caption("")
        col.addView(counter, lp(top = dp(16)))
        heading = headline("")
        col.addView(heading, lp(top = dp(8)))
        body = text("")
        col.addView(body, lp(top = dp(16)))
        val btns = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        allow = button("", BtnStyle.FILLED) { steps[step].action(this) { next() } }
        skip = button(getString(R.string.btn_skip), BtnStyle.TEXT) { next() }
        btns.addView(allow, lp(top = dp(24)))
        btns.addView(skip, lp(top = dp(8)))
        col.addView(btns)
        col.addView(caption(getString(R.string.setup_reopen)), lp(top = dp(24)))
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (step > 0) { step--; render() } else finishSetup() }
        })
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putInt("step", step) }

    private fun render() {
        val s = steps[step]
        counter.text = getString(R.string.setup_step_fmt, step + 1, steps.size)
        heading.text = getString(s.title)
        body.text = getString(s.body)
        allow.text = getString(s.allow)
        skip.text = getString(if (step == steps.size - 1) R.string.btn_finish else R.string.btn_skip)
    }

    private fun next() {
        if (step < steps.size - 1) { step++; render() } else finishSetup()
    }

    private fun finishSetup() {
        lifecycleScope.launch {
            BoostController.repo.settings.update { it.copy(setupDone = true) }
            finish()
        }
    }
}
