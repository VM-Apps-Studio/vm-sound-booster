package com.kaushal.vmsoundbooster.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.kaushal.vmsoundbooster.R
import com.kaushal.vmsoundbooster.audio.AudioEngine
import com.kaushal.vmsoundbooster.core.BoostController
import com.kaushal.vmsoundbooster.data.PlayerItemEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * In-app player (Media3 ExoPlayer). Its audio session always carries the boost chain, so boost works here even
 * when no other method works on this phone. Files come from the Android file picker (no storage permission).
 */
@OptIn(UnstableApi::class)
class PlayerActivity : BaseActivity() {
    private var player: ExoPlayer? = null
    private var sessionId = 0
    private var loadedUris: List<String> = emptyList()
    private var items: List<PlayerItemEntity> = emptyList()
    private lateinit var list: LinearLayout
    private lateinit var errorText: android.widget.TextView
    private lateinit var loopBtn: com.google.android.material.button.MaterialButton
    private lateinit var speedBtn: com.google.android.material.button.MaterialButton

    private val picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> if (uris.isNotEmpty()) add(uris) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = setScreen(getString(R.string.screen_player))
        col.addView(statusChip(getString(R.string.player_label), true), lp(WRAP, WRAP, bottom = dp(8)))
        val boostLine = caption("")
        col.addView(boostLine, lp(bottom = dp(8)))

        val p = ExoPlayer.Builder(this).build()
        sessionId = Util.generateAudioSessionIdV21(this)
        p.setAudioSessionId(sessionId)
        AudioEngine.attachOwn(sessionId)
        player = p
        val pv = PlayerView(this).apply {
            player = p
            useController = true
            setShowNextButton(true); setShowPreviousButton(true)
            controllerShowTimeoutMs = 4000
            contentDescription = getString(R.string.cd_player)
            setBackgroundColor(0xFF000000.toInt())
        }
        col.addView(pv, LinearLayout.LayoutParams(MATCH, dp(230)))
        errorText = text("", colorAttr = com.google.android.material.R.attr.colorError)
        col.addView(errorText, lp(top = dp(4)))
        errorText.gone(true)

        val r = row()
        speedBtn = button(getString(R.string.speed_fmt, "1.0"), BtnStyle.OUTLINED) { pickSpeed() }
        loopBtn = button("", BtnStyle.OUTLINED) { cycleLoop() }
        r.addView(speedBtn, lp(0, WRAP, weight = 1f).apply { marginEnd = dp(8) })
        r.addView(loopBtn, lp(0, WRAP, weight = 1f))
        col.addView(r, lp(top = dp(8)))
        col.addView(button(getString(R.string.player_add), BtnStyle.FILLED, R.drawable.ic_add) {
            picker.launch(arrayOf("audio/*", "video/*"))
        }, lp(top = dp(8)))
        list = column()
        col.addView(list, lp(top = dp(12)))
        col.addView(button(getString(R.string.player_clear), BtnStyle.TEXT) {
            if (items.isNotEmpty()) confirm(getString(R.string.player_clear), getString(R.string.player_clear_msg), getString(R.string.player_clear)) {
                lifecycleScope.launch { BoostController.repo.clearPlayer() }
            }
        }, lp(WRAP, WRAP, bottom = dp(24)))
        updateLoop()

        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                errorText.text = getString(R.string.player_error); errorText.gone(false)
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { errorText.gone(true); render() }
        })

        BoostController.repo.playerItems.collectOnStart { l -> items = l; load(l); render() }
        combine(BoostController.settings, AudioEngine.status) { s, st -> s to st }.collectOnStart { (s, st) ->
            boostLine.text = when {
                !s.enabled -> getString(R.string.player_boost_off)
                st.ownSessions > 0 -> getString(R.string.player_boost_on_fmt, s.boostPercent)
                else -> getString(R.string.player_boost_failed)
            }
        }
    }

    private fun add(uris: List<Uri>) = lifecycleScope.launch {
        val triples = withContext(Dispatchers.IO) {
            uris.map { u ->
                try { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Throwable) {}
                val name = try {
                    contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                } catch (_: Throwable) { null } ?: u.lastPathSegment ?: "?"
                val video = contentResolver.getType(u)?.startsWith("video") == true
                Triple(u.toString(), name, video)
            }
        }
        BoostController.repo.addPlayerItems(triples)
    }

    private fun load(l: List<PlayerItemEntity>) {
        val p = player ?: return
        val uris = l.map { it.uri }
        if (uris == loadedUris) return
        val wasEmpty = loadedUris.isEmpty()
        val currentUri = loadedUris.getOrNull(p.currentMediaItemIndex)
        loadedUris = uris
        val pos = p.currentPosition
        p.setMediaItems(l.map { MediaItem.Builder().setUri(it.uri).setMediaId(it.id.toString()).build() },
            uris.indexOf(currentUri).coerceAtLeast(0), if (uris.contains(currentUri)) pos else 0L)
        p.prepare()
        if (wasEmpty && uris.isNotEmpty()) p.playWhenReady = false
    }

    private fun render() {
        list.removeAllViews()
        if (items.isEmpty()) {
            list.addView(caption(getString(R.string.player_empty)))
            return
        }
        val cur = player?.currentMediaItemIndex ?: -1
        items.forEachIndexed { i, item ->
            val (card, inner) = card()
            val r = row()
            val t = column()
            t.addView(title(item.title).apply { maxLines = 2 })
            t.addView(caption(getString(if (item.isVideo) R.string.player_video else R.string.player_audio)))
            r.addView(t, lp(0, WRAP, weight = 1f))
            if (i == cur) r.addView(statusChip(getString(R.string.label_playing), true))
            r.addView(iconButton(R.drawable.ic_play, getString(R.string.cd_play_item, item.title)) { player?.let { p -> p.seekTo(i, 0L); p.play() } })
            r.addView(iconButton(R.drawable.ic_close, getString(R.string.cd_remove_item, item.title)) {
                lifecycleScope.launch { BoostController.repo.removePlayerItem(item.id) }
            })
            inner.addView(r)
            list.addView(card)
        }
    }

    private val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    private fun pickSpeed() {
        val labels = speeds.map { "${it}x" }.toTypedArray()
        val cur = speeds.indexOf(player?.playbackParameters?.speed ?: 1f)
        MaterialAlertDialogBuilder(this).setTitle(R.string.player_speed)
            .setSingleChoiceItems(labels, cur) { d, i ->
                player?.setPlaybackSpeed(speeds[i]); speedBtn.text = getString(R.string.speed_fmt, speeds[i].toString()); d.dismiss()
            }.setNegativeButton(R.string.cancel, null).show()
    }

    private fun cycleLoop() {
        val p = player ?: return
        p.repeatMode = when (p.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL
            else -> Player.REPEAT_MODE_OFF
        }
        updateLoop()
    }

    private fun updateLoop() {
        loopBtn.text = getString(when (player?.repeatMode) {
            Player.REPEAT_MODE_ONE -> R.string.loop_one
            Player.REPEAT_MODE_ALL -> R.string.loop_all
            else -> R.string.loop_off
        })
    }

    override fun onDestroy() {
        AudioEngine.detachOwn(sessionId)
        player?.release(); player = null
        super.onDestroy()
    }
}
