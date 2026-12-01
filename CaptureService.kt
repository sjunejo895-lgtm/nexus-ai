package com.nexus.coach.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.nexus.coach.MainActivity
import com.nexus.coach.analysis.Advice
import com.nexus.coach.analysis.MistakeEngine
import com.nexus.coach.analysis.MotionAnalyzer
import com.nexus.coach.data.Db
import com.nexus.coach.data.Prefs
import com.nexus.coach.analysis.hyp

/**
 * Runs the live coach.
 *
 * Privacy design: frames are shrunk to 320x180, reduced to an 80x45 grayscale grid and thrown away
 * immediately. Nothing is written to disk and the app has no INTERNET permission. The service only
 * READS the screen; it never injects touches, moves aim or touches the game's files or memory.
 */
class CaptureService : Service() {

    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val A_STOP = "com.nexus.coach.STOP"
        const val A_PAUSE = "com.nexus.coach.PAUSE"
        const val A_RESUME = "com.nexus.coach.RESUME"
        private const val CHANNEL = "nexus_live"
        private const val NID = 7
        private const val CAP_W = 320
        private const val CAP_H = 180
        private const val WARMUP_MS = 8000L   // time to switch from this app to the game
    }

    private lateinit var prefs: Prefs
    private lateinit var bgThread: HandlerThread
    private lateinit var bg: Handler
    private val main = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var analyzer = MotionAnalyzer()
    private var voice: VoiceCoach? = null
    private var overlay: Overlay? = null
    @Volatile private var running = false
    @Volatile private var paused = false
    private var startMs = 0L
    private var lastSample = 0L
    private var intervalMs = 150L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        bgThread = HandlerThread("nexus-analysis").also { it.start() }
        bg = Handler(bgThread.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            A_STOP -> stopSession(true)
            A_PAUSE -> setPaused(true)
            A_RESUME -> setPaused(false)
            else -> if (!running && intent != null) start(intent)
        }
        return START_NOT_STICKY
    }

    // ---- start / stop ---------------------------------------------------------------------
    private fun start(i: Intent) {
        val code = i.getIntExtra(EXTRA_CODE, 0)
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        else @Suppress("DEPRECATION") i.getParcelableExtra(EXTRA_DATA)

        // Android 14/15: the foreground service (type mediaProjection) must be running BEFORE
        // the projection token is turned into a MediaProjection.
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Live coach", NotificationManager.IMPORTANCE_LOW))
        ServiceCompat.startForeground(this, NID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)

        val mp = try {
            if (data == null) null
            else getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data)
        } catch (e: Exception) { null }
        if (mp == null) {
            CoachState.ui.value = LiveUi(advice = "Screen capture permission was not granted.")
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return
        }
        projection = mp
        // Android 14+ requires a callback to be registered before creating the virtual display.
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { main.post { stopSession(true) } }   // user ended sharing from the system
        }, main)

        val r = ImageReader.newInstance(CAP_W, CAP_H, PixelFormat.RGBA_8888, 2)
        r.setOnImageAvailableListener({ onImage(it) }, bg)
        reader = r
        display = mp.createVirtualDisplay(
            "nexus-analysis", CAP_W, CAP_H, resources.displayMetrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, bg
        )

        analyzer = MotionAnalyzer()
        intervalMs = prefs.effectiveInterval().toLong()
        paused = false
        startMs = SystemClock.elapsedRealtime()
        lastSample = 0L
        running = true
        voice = VoiceCoach(this, prefs)
        if (Settings.canDrawOverlays(this)) overlay = Overlay().also { it.show() }
        CoachState.ui.value = LiveUi(running = true, warmup = true, advice = "Switch to your game now.")
        main.post(tick)
    }

    private fun stopSession(save: Boolean) {
        if (!running) { stopSelf(); return }
        running = false
        main.removeCallbacks(tick)
        val mp = projection; projection = null          // cleared first so onStop() is a no-op
        display?.release(); display = null
        reader?.setOnImageAvailableListener(null, null); reader?.close(); reader = null
        try { mp?.stop() } catch (e: Exception) { }

        var id = -1L
        if (save) {
            val m = analyzer.metrics()
            val dur = ((SystemClock.elapsedRealtime() - startMs) / 1000).toInt()
            if (m.samples >= 30) {   // too little data is not saved as a fake session
                id = Db.get(this).addSession(System.currentTimeMillis() - dur * 1000L, dur, m, MistakeEngine.fromAim(m))
            }
        }
        overlay?.remove(); overlay = null
        voice?.shutdown(); voice = null
        CoachState.ui.value = LiveUi(lastSessionId = id)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun setPaused(p: Boolean) {
        if (!running) return
        paused = p
        if (!p) analyzer.resetPrev()                   // never compare across a pause
        overlay?.refresh()
        CoachState.ui.value = CoachState.ui.value.copy(paused = p)
    }

    private fun toggleMute() {
        voice?.let { it.muted = !it.muted }
        overlay?.refresh()
    }

    override fun onDestroy() {
        if (running) stopSession(false)
        bgThread.quitSafely()
        super.onDestroy()
    }

    // ---- frame handling (runs on the background thread) ------------------------------------
    private fun onImage(r: ImageReader) {
        val img = r.acquireLatestImage() ?: return
        try {
            val now = SystemClock.elapsedRealtime()
            if (!running || paused || now - startMs < WARMUP_MS || now - lastSample < intervalMs) return
            lastSample = now
            val plane = img.planes[0]
            val buf = plane.buffer
            val rs = plane.rowStride
            val ps = plane.pixelStride
            val gw = MotionAnalyzer.GW
            val gh = MotionAnalyzer.GH
            val sx = img.width / gw
            val sy = img.height / gh
            val gray = ByteArray(gw * gh)
            for (gy in 0 until gh) {
                val row = gy * sy * rs
                for (gx in 0 until gw) {
                    val o = row + gx * sx * ps
                    val rr = buf.get(o).toInt() and 255
                    val gg = buf.get(o + 1).toInt() and 255
                    val bb = buf.get(o + 2).toInt() and 255
                    gray[gy * gw + gx] = ((rr * 77 + gg * 150 + bb * 29) shr 8).toByte()
                }
            }
            analyzer.onFrame(gray, now)
        } finally {
            img.close()
        }
    }

    // ---- once-a-second status update, advice, voice ---------------------------------------
    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            val now = SystemClock.elapsedRealtime()
            val warm = now - startMs < WARMUP_MS
            val key = if (paused || warm) null else analyzer.liveAdvice()
            val text = when {
                warm -> "Switch to your game now. Analysis starts in ${(WARMUP_MS - (now - startMs)) / 1000 + 1}s."
                paused -> "Paused. No frames are being analysed."
                key != null -> Advice.text(key, prefs.lang)
                else -> "Watching your view movement..."
            }
            val m = analyzer.metrics()
            CoachState.ui.value = LiveUi(true, paused, warm, text, m.samples, ((now - startMs) / 1000).toInt(), m.score, -1)
            overlay?.setAdvice(text)
            if (key != null) voice?.maybeSpeak(key, text)
            main.postDelayed(this, 1000)
        }
    }

    // ---- notification -----------------------------------------------------------------------
    private fun notification(): Notification {
        val stop = PendingIntent.getService(this, 1, Intent(this, CaptureService::class.java).setAction(A_STOP), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("NEXUS AI is analysing your screen")
            .setContentText("On-device only. Nothing is saved or uploaded. Tap STOP to end.")
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "STOP", stop)
            .build()
    }

    // =========================================================================================
    // Floating coach: draggable bubble + expandable panel. Plain Views (no Compose) because an
    // overlay window has no Activity lifecycle. It only displays advice; it cannot control the game.
    // =========================================================================================
    private inner class Overlay {
        private val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        private val d = resources.displayMetrics.density
        private val scale = prefs.panelScale
        private val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = prefs.overlayX; y = prefs.overlayY; alpha = prefs.overlayAlpha }

        private val root = LinearLayout(this@CaptureService).apply { orientation = LinearLayout.VERTICAL }
        private val bubble = TextView(this@CaptureService)
        private val panel = LinearLayout(this@CaptureService)
        private val adviceView = TextView(this@CaptureService)
        private var expanded = false
        private var ox = 0f; private var oy = 0f; private var downX = 0f; private var downY = 0f
        private var moved = false

        private fun sp(v: Float) = (v * d * scale).toInt()
        private fun shape(color: Int, radius: Float) = GradientDrawable().apply { setColor(color); cornerRadius = radius * d }

        private fun btn(label: String, onClick: () -> Unit) = TextView(this@CaptureService).apply {
            text = label; setTextColor(Color.WHITE); textSize = 12f * scale; typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER; setPadding(sp(10f), sp(8f), sp(10f), sp(8f))
            background = shape(0xFF2A2D36.toInt(), 10f); setOnClickListener { onClick() }
        }

        private val pauseBtn = btn("PAUSE") { setPaused(!paused) }
        private val muteBtn = btn("MUTE") { toggleMute() }

        private fun drag(onTap: (() -> Unit)?) = View.OnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { ox = lp.x - e.rawX; oy = lp.y - e.rawY; downX = e.rawX; downY = e.rawY; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    if (hyp(e.rawX - downX, e.rawY - downY) > 12 * d) moved = true
                    lp.x = (e.rawX + ox).toInt(); lp.y = (e.rawY + oy).toInt()
                    try { wm.updateViewLayout(root, lp) } catch (ex: Exception) { }
                    true
                }
                MotionEvent.ACTION_UP -> { if (!moved) onTap?.invoke(); prefs.overlayX = lp.x; prefs.overlayY = lp.y; true }
                else -> false
            }
        }

        private fun row(vararg v: View) = LinearLayout(this@CaptureService).apply {
            orientation = LinearLayout.HORIZONTAL
            v.forEach { addView(it, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(sp(2f), sp(2f), sp(2f), sp(2f)) }) }
        }

        private fun openApp(route: String) {
            try {
                startActivity(Intent(this@CaptureService, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("route", route))
            } catch (e: Exception) { }
        }

        init {
            bubble.apply {
                text = "N"; gravity = Gravity.CENTER; setTextColor(Color.WHITE); textSize = 20f; typeface = Typeface.DEFAULT_BOLD
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFE5233B.toInt()); setStroke((2 * d).toInt(), 0xFF00E5FF.toInt()) }
                layoutParams = LinearLayout.LayoutParams((48 * d).toInt(), (48 * d).toInt())
                setOnTouchListener(drag { toggle() })
            }
            val title = TextView(this@CaptureService).apply {
                text = "● LIVE  NEXUS AI"; setTextColor(0xFFE5233B.toInt()); typeface = Typeface.DEFAULT_BOLD
                textSize = 13f * scale; setOnTouchListener(drag(null))
            }
            val head = LinearLayout(this@CaptureService).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(btn("–") { toggle() })
                addView(btn("✕") { stopSession(true) })     // close = stop screen capture immediately
            }
            adviceView.apply {
                setTextColor(Color.WHITE); textSize = 14f * scale; text = "Starting..."
                setPadding(0, sp(8f), 0, sp(8f))
            }
            panel.apply {
                orientation = LinearLayout.VERTICAL
                background = shape(0xF214161A.toInt(), 14f)
                setPadding(sp(12f), sp(10f), sp(12f), sp(10f))
                addView(head); addView(adviceView)
                addView(row(pauseBtn, muteBtn))
                addView(row(btn("SENSITIVITY") { openApp("sens") }, btn("HUD") { openApp("hud") }))
                visibility = View.GONE
                layoutParams = LinearLayout.LayoutParams(sp(240f), LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            root.addView(bubble)
            root.addView(panel)
        }

        private fun toggle() {
            expanded = !expanded
            panel.visibility = if (expanded) View.VISIBLE else View.GONE
        }

        fun show() { try { wm.addView(root, lp) } catch (e: Exception) { } }
        fun remove() { try { wm.removeView(root) } catch (e: Exception) { } }
        fun setAdvice(t: String) { adviceView.text = t }
        fun refresh() {
            pauseBtn.text = if (paused) "RESUME" else "PAUSE"
            muteBtn.text = if (voice?.muted == true) "UNMUTE" else "MUTE"
        }
    }
}
