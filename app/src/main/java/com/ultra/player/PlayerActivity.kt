package com.ultra.player

import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.*
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlin.math.abs

class PlayerActivity : ComponentActivity() {
    private lateinit var player: ExoPlayer
    private lateinit var view: PlayerView
    private lateinit var bar: LinearLayout
    private val prefs by lazy { getSharedPreferences("ultra", 0) }

    private val subtitlePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) addSubtitle(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val ids = intent.getLongArrayExtra("ids") ?: return finish()
        player = ExoPlayer.Builder(this).setSeekBackIncrementMs(10000).setSeekForwardIncrementMs(10000).build()
        player.setAudioAttributes(AudioAttributes.DEFAULT, true)
        view = PlayerView(this)
        view.player = player
        view.setShowSubtitleButton(true)
        bar = LinearLayout(this)
        val speeds = floatArrayOf(1f, 1.25f, 1.5f, 2f, 3f, 4f, 0.25f, 0.5f, 0.75f)
        val initial = prefs.getFloat("speed", 1f)
        var speed = speeds.indexOfFirst { it == initial }.coerceAtLeast(0)
        player.setPlaybackSpeed(initial)
        button("${initial}x") { speed = (speed + 1) % speeds.size; player.setPlaybackSpeed(speeds[speed]); it.text = "${speeds[speed]}x" }
        button("Ratio") {
            view.resizeMode = if (view.resizeMode == AspectRatioFrameLayout.RESIZE_MODE_FIT)
                AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        button("Rotate") {
            requestedOrientation = if (resources.configuration.orientation == 1)
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
        button("Sub") { subtitlePicker.launch(arrayOf("*/*")) }
        button("PiP") { enterPictureInPictureMode(PictureInPictureParams.Builder().build()) }
        button("Repeat: off") {
            player.repeatMode = (player.repeatMode + 1) % 3
            it.text = "Repeat: " + listOf("off", "one", "all")[player.repeatMode]
        }
        button("Shuffle: off") {
            player.shuffleModeEnabled = !player.shuffleModeEnabled
            it.text = if (player.shuffleModeEnabled) "Shuffle: on" else "Shuffle: off"
        }
        var minutes = 0
        val sleep = Runnable { player.pause() }
        button("Sleep: off") {
            minutes = if (minutes >= 60) 0 else minutes + 15
            view.removeCallbacks(sleep)
            if (minutes > 0) view.postDelayed(sleep, minutes * 60000L)
            it.text = if (minutes > 0) "Sleep: ${minutes}m" else "Sleep: off"
        }
        view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { bar.visibility = it })
        val root = FrameLayout(this)
        root.addView(view)
        root.addView(HorizontalScrollView(this).apply { addView(bar) }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = 90 })
        setContentView(root)
        gestures()

        val start = savedInstanceState?.getInt("index") ?: intent.getIntExtra("index", 0)
        player.setMediaItems(ids.map {
            MediaItem.Builder().setUri(videoUri(it)).setMediaId(it.toString()).build()
        }, start, if (prefs.getBoolean("resume", true)) prefs.getLong("pos${ids[start]}", 0) else 0L)
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                prefs.edit().putLong("last${item?.mediaId}", System.currentTimeMillis()).apply()
            }
            override fun onPlayerError(error: PlaybackException) {
                Toast.makeText(this@PlayerActivity, "Cannot play: ${error.errorCodeName}", Toast.LENGTH_LONG).show()
            }
        })
        prefs.edit().putLong("last${ids[start]}", System.currentTimeMillis()).apply()
        player.prepare()
        player.play()
    }

    private fun button(label: String, click: (Button) -> Unit) {
        val b = Button(this)
        b.text = label
        b.minWidth = 0
        b.minimumWidth = 0
        b.setOnClickListener { click(b) }
        bar.addView(b)
    }

    private fun gestures() {
        val audio = getSystemService(AUDIO_SERVICE) as AudioManager
        var travelled = 0f
        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean { travelled = 0f; return true }
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (view.isControllerFullyVisible) view.hideController() else view.showController()
                return true
            }
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (e.x < view.width / 2) player.seekBack() else player.seekForward()
                return true
            }
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                if (abs(dx) > abs(dy)) return false
                travelled += dy
                if (abs(travelled) < 60) return true
                val step = if (travelled > 0) 1 else -1
                travelled = 0f
                if (e2.x > view.width / 2) {
                    audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, step, AudioManager.FLAG_SHOW_UI)
                } else {
                    val p = window.attributes
                    val now = if (p.screenBrightness < 0) 0.5f else p.screenBrightness
                    p.screenBrightness = (now + step * 0.07f).coerceIn(0.05f, 1f)
                    window.attributes = p
                }
                return true
            }
        })
        view.setOnTouchListener { _, event -> detector.onTouchEvent(event); true }
    }

    private fun addSubtitle(uri: Uri) {
        val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: ""
        val type = when (name.substringAfterLast('.').lowercase()) {
            "srt" -> MimeTypes.APPLICATION_SUBRIP
            "vtt" -> MimeTypes.TEXT_VTT
            "ass", "ssa" -> MimeTypes.TEXT_SSA
            else -> return Toast.makeText(this, "Choose SRT, VTT or ASS", Toast.LENGTH_SHORT).show()
        }
        val sub = MediaItem.SubtitleConfiguration.Builder(uri).setMimeType(type)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
        val index = player.currentMediaItemIndex
        val position = player.currentPosition
        val items = List(player.mediaItemCount) { player.getMediaItemAt(it) }.toMutableList()
        items[index] = items[index].buildUpon().setSubtitleConfigurations(listOf(sub)).build()
        player.setMediaItems(items, index, position)
        player.prepare()
        player.play()
    }

    private fun save() {
        val id = player.currentMediaItem?.mediaId ?: return
        val done = player.duration > 0 && player.currentPosition > player.duration - 5000
        prefs.edit().putLong("pos$id", if (done) 0 else player.currentPosition).apply()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (::player.isInitialized && player.isPlaying) enterPictureInPictureMode(PictureInPictureParams.Builder().build())
    }
    override fun onPictureInPictureModeChanged(inPip: Boolean, config: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(inPip, config)
        view.useController = !inPip
        if (inPip) bar.visibility = View.GONE
    }
    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        if (::player.isInitialized) out.putInt("index", player.currentMediaItemIndex)
    }
    override fun onStop() {
        if (::player.isInitialized) { save(); player.pause() }
        super.onStop()
    }
    override fun onDestroy() {
        if (::player.isInitialized) player.release()
        super.onDestroy()
    }
}
