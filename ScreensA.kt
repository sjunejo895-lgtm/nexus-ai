package com.nexus.coach.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.nexus.coach.analysis.Hud
import com.nexus.coach.analysis.MistakeEngine
import com.nexus.coach.analysis.SensP
import com.nexus.coach.analysis.SensitivityAdvisor
import com.nexus.coach.data.Db
import com.nexus.coach.data.Mistake
import com.nexus.coach.data.Prefs
import com.nexus.coach.service.CaptureService
import com.nexus.coach.service.CoachState
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal fun screenDp(ctx: Context): Pair<Float, Float> {
    val dm = ctx.resources.displayMetrics
    return Pair(max(dm.widthPixels, dm.heightPixels) / dm.density, min(dm.widthPixels, dm.heightPixels) / dm.density)
}

private fun fmt(ts: Long): String = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(ts))

@Composable
internal fun KV(k: String, v: String) {
    Row(Modifier.fillMaxWidth()) { T(k, NX.Muted, 14, modifier = Modifier.weight(1f)); T(v, NX.Text, 14, FontWeight.Bold) }
}

@Composable
internal fun Chips(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (key, label) -> FilterChip(selected = key == selected, onClick = { onSelect(key) }, label = { Text(label) }) }
    }
}

@Composable
fun MistakeCard(m: Mistake) {
    NCard {
        T(m.title, NX.Red, 17, FontWeight.Black)
        SevBar(m.severity)
        T("Observed: ${m.observation}", NX.Text, 14)
        T("Why it hurts: ${m.why}", NX.Muted, 13)
        T("Fix: ${m.fix}", NX.Text, 14)
        T("Practice: ${m.exercise}", NX.Neon, 13)
    }
}

@Composable
private fun TwoButtons(a: Pair<String, String>, b: Pair<String, String>, go: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        NButton(a.first, Modifier.weight(1f)) { go(a.second) }
        NButton(b.first, Modifier.weight(1f)) { go(b.second) }
    }
}

// =============================================================================================
// Dashboard
// =============================================================================================
@Composable
fun HomeScreen(db: Db, prefs: Prefs, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val ui by CoachState.ui.collectAsState()
    val sessions = remember(ui.running) { db.sessions(30) }
    val touch = remember(ui.running) { db.latest("touch") }
    val (wDp, hDp) = remember { screenDp(ctx) }
    val hudEff = remember { if (prefs.hudJson.isEmpty()) -1 else Hud.check(Hud.fromJson(prefs.hudJson), wDp, hDp).efficiency }
    val profile = remember { db.profiles().firstOrNull { it.id == prefs.activeProfile }?.name }
    val scores = sessions.filter { it.metrics.score >= 0 }.reversed().map { it.metrics.score.toFloat() }

    Column(
        Modifier.fillMaxSize().background(NX.Bg).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("NEXUS AI", color = NX.Red, fontSize = 36.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp)
        Text("LIVE GAMING COACH", color = NX.Neon, fontSize = 13.sp, letterSpacing = 5.sp, fontWeight = FontWeight.Bold)

        NCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(if (ui.running) NX.Good else NX.Muted))
                T(if (ui.running) (if (ui.paused) "  Analysis paused" else "  Analysis ACTIVE") else "  Analysis idle", NX.Text, 16, FontWeight.Bold)
            }
            if (ui.running) T(ui.advice, NX.Muted, 14)
        }
        NCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Ring(sessions.firstOrNull()?.metrics?.score ?: -1, "View score", NX.Red)
                Ring(hudEff, "HUD efficiency")
                Ring(touch?.score?.roundToInt() ?: -1, "Touch consistency", NX.Good)
            }
            T("Movement and positioning scores are not shown: judging them needs a trained vision model, which this app does not include.", NX.Muted, 12)
        }
        NCard {
            T("View-score history", NX.Text, 15, FontWeight.Bold)
            Spark(scores)
            T(if (profile != null) "Sensitivity profile: $profile" else "No sensitivity profile saved yet", NX.Muted, 13)
            T("Sessions: ${sessions.size}  |  Minutes analysed: ${sessions.sumOf { it.durationSec } / 60}", NX.Muted, 13)
            sessions.firstOrNull()?.mistakes?.take(3)?.forEach { T("- ${it.title}", NX.Text, 13) }
        }
        NButton("START LIVE COACH", Modifier.fillMaxWidth(), true) { go("live") }
        TwoButtons("AIM ANALYSIS" to "aim", "TOUCH ANALYSIS" to "touch", go)
        TwoButtons("HUD ANALYZER" to "hud", "SENSITIVITY ADVISOR" to "sens", go)
        TwoButtons("MISTAKE REPORT" to "mistakes", "TRAINING MODE" to "train", go)
        TwoButtons("SESSION HISTORY" to "history", "SETTINGS" to "settings", go)
    }
}

// =============================================================================================
// Live coach: permissions + start / pause / stop
// =============================================================================================
@Composable
fun LiveScreen(prefs: Prefs, back: () -> Unit, openReport: (Long) -> Unit) {
    val ctx = LocalContext.current
    val ui by CoachState.ui.collectAsState()
    var overlayOk by remember { mutableStateOf(Settings.canDrawOverlays(ctx)) }
    var saver by remember { mutableStateOf(prefs.batterySaver) }
    LaunchedEffect(Unit) { while (true) { overlayOk = Settings.canDrawOverlays(ctx); delay(1000) } }

    val capture = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        if (r.resultCode == Activity.RESULT_OK && data != null) {
            ContextCompat.startForegroundService(
                ctx, Intent(ctx, CaptureService::class.java)
                    .putExtra(CaptureService.EXTRA_CODE, r.resultCode).putExtra(CaptureService.EXTRA_DATA, data)
            )
        }
    }
    fun startCapture() {
        capture.launch(ctx.getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
    }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { startCapture() }
    fun cmd(a: String) { ctx.startService(Intent(ctx, CaptureService::class.java).setAction(a)) }

    Screen("LIVE COACH", back) {
        NCard {
            T(if (ui.running) "ANALYSIS ACTIVE" else "Ready", if (ui.running) NX.Good else NX.Text, 20, FontWeight.Black)
            if (ui.running) {
                T(ui.advice, NX.Text, 16)
                T("Time ${ui.elapsedSec}s  |  samples ${ui.samples}  |  score ${if (ui.score < 0) "--" else ui.score.toString()}", NX.Muted, 13)
            } else {
                T("The coach watches your screen on this phone only. Nothing is recorded or uploaded, and you can stop it at any time.", NX.Muted, 14)
            }
        }
        if (!ui.running) {
            NCard {
                T("Floating coach (recommended)", NX.Text, 15, FontWeight.Bold)
                T(if (overlayOk) "Overlay permission granted." else "Needed to show the coach bubble over your game.", NX.Muted, 13)
                if (!overlayOk) NButton("ALLOW OVERLAY", Modifier.fillMaxWidth()) {
                    ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
                }
                T("Press START, accept Android's screen-sharing prompt, then open your game. Analysis begins after 8 seconds.", NX.Muted, 13)
            }
            SettingSwitch("Battery saver (analyse every 300 ms or slower)", saver) { saver = it; prefs.batterySaver = it }
            T("Analysis interval: ${prefs.effectiveInterval()} ms (change it in Settings)", NX.Muted, 12)
            NButton("START LIVE COACH", Modifier.fillMaxWidth(), true) {
                if (Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) notif.launch(Manifest.permission.POST_NOTIFICATIONS) else startCapture()
            }
            if (ui.advice.isNotEmpty()) T(ui.advice, NX.Red, 13)
            if (ui.lastSessionId > 0) NButton("OPEN SESSION REPORT", Modifier.fillMaxWidth()) { openReport(ui.lastSessionId) }
        } else {
            NButton(if (ui.paused) "RESUME" else "PAUSE", Modifier.fillMaxWidth()) { cmd(if (ui.paused) CaptureService.A_RESUME else CaptureService.A_PAUSE) }
            NButton("STOP ANALYSIS", Modifier.fillMaxWidth(), true) { cmd(CaptureService.A_STOP) }
        }
    }
}

// =============================================================================================
// Aim analysis (latest session) and mistake report
// =============================================================================================
@Composable
fun AimScreen(db: Db, back: () -> Unit) {
    val s = remember { db.sessions(1).firstOrNull() }
    Screen("AIM ANALYSIS", back) {
        if (s == null || s.metrics.score < 0) {
            NCard { T("No analysed session yet. Run the Live Coach for at least a minute of real gameplay.", NX.Muted) }
        } else {
            val m = s.metrics
            NCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { Ring(m.score, "View-movement score", NX.Red) }
                T("Latest session: ${fmt(s.startMs)}, ${s.durationSec}s. The score is a heuristic estimate of how smooth and controlled your view movement was.", NX.Muted, 13)
            }
            NCard {
                T("What was measured", NX.Text, 16, FontWeight.Bold)
                KV("Large view swings", "${m.bigMoves}")
                KV("Followed by a pull-back (overshoot)", "${m.overshoots}")
                KV("Followed by a second push (stopped short)", "${m.undershoots}")
                KV("Direction changes", "${m.reversals}")
                KV("Average view speed", "${m.avgSpeed.roundToInt()} units/s")
                KV("Peak view speed", "${m.peakSpeed.roundToInt()} units/s")
                KV("Jerkiness index", "%.2f".format(m.jerk))
                KV("View still", "${(m.idleRatio * 100).roundToInt()}% of the time")
            }
            NCard {
                T("Plain-language summary", NX.Text, 16, FontWeight.Bold)
                T(if (m.bigMoves >= 5 && m.overshoots.toFloat() / m.bigMoves >= 0.25f) "You often swing past where you wanted to look and have to pull back." else "Your large swings mostly landed without a pull-back.", NX.Text, 14)
                T(if (m.bigMoves >= 5 && m.undershoots.toFloat() / m.bigMoves >= 0.30f) "Many of your drags stopped short and needed a second push." else "Your drags rarely needed a second push.", NX.Text, 14)
                T(if (m.jerk >= 1.2f) "Your movement was jerky; smoother starts and stops will help." else "Your movement speed was fairly smooth.", NX.Text, 14)
            }
        }
        NCard {
            T("Not measured (and not claimed)", NX.Red, 15, FontWeight.Bold)
            T("Crosshair height or placement, how close your aim is to an enemy, firing timing and reaction to enemies all need enemy and crosshair detection from a trained vision model. This version measures only how your view moves. Reaction timing is measured in Training mode instead.", NX.Muted, 13)
        }
    }
}

@Composable
fun MistakeScreen(db: Db, prefs: Prefs, back: () -> Unit) {
    val ctx = LocalContext.current
    val (wDp, hDp) = remember { screenDp(ctx) }
    val aim = remember { db.sessions(1).firstOrNull()?.mistakes ?: emptyList() }
    val extra = remember { MistakeEngine.fromTraining(db) + MistakeEngine.fromHud(prefs, wDp, hDp) }
    Screen("MISTAKE REPORT", back) {
        val all = (aim + extra).sortedByDescending { it.severity }
        if (all.isEmpty()) NCard { T("No mistakes found yet. Run a live session, or do the training exercises and HUD analyzer, then come back.", NX.Muted) }
        all.forEach { MistakeCard(it) }
        NCard {
            T("Not detected", NX.Red, 15, FontWeight.Bold)
            T("Poor crosshair placement, exposing yourself without cover, poor positioning and bad timing cannot be seen from view movement alone. They are not reported.", NX.Muted, 13)
        }
    }
}

// =============================================================================================
// Session history + report
// =============================================================================================
@Composable
fun HistoryScreen(db: Db, back: () -> Unit, open: (Long) -> Unit) {
    val list = remember { db.sessions(100) }
    Screen("SESSION HISTORY", back) {
        if (list.isEmpty()) NCard { T("No saved sessions yet. A session is saved when you stop the Live Coach after about 30 seconds of gameplay.", NX.Muted) }
        list.forEach { s ->
            NCard(Modifier.clickable { open(s.id) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        T(fmt(s.startMs), NX.Text, 16, FontWeight.Bold)
                        T("${s.durationSec}s  |  ${s.mistakes.size} findings", NX.Muted, 13)
                    }
                    T(if (s.metrics.score < 0) "--" else "${s.metrics.score}", NX.Red, 26, FontWeight.Black)
                }
            }
        }
    }
}

@Composable
fun ReportScreen(db: Db, prefs: Prefs, id: Long, back: () -> Unit) {
    val ctx = LocalContext.current
    val (wDp, hDp) = remember { screenDp(ctx) }
    val s = remember(id) { db.session(id) }
    var deleted by remember { mutableStateOf(false) }
    Screen("SESSION REPORT", back) {
        if (s == null || deleted) { T("Session not found.", NX.Muted); return@Screen }
        val m = s.metrics
        val all = db.sessions(100)
        val older = all.firstOrNull { it.id < s.id && it.metrics.score >= 0 }
        val train = remember { MistakeEngine.fromTraining(db) }
        val touch = remember { db.latest("touch") }
        val profile = remember { db.profiles().firstOrNull { it.id == prefs.activeProfile } }

        NCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { Ring(m.score, "Overall view score", NX.Red) }
            T("${fmt(s.startMs)}  |  ${s.durationSec}s. The overall score covers view movement only; other areas are listed below.", NX.Muted, 13)
        }
        NCard {
            T("Aim analysis", NX.Text, 16, FontWeight.Bold)
            KV("Large swings", "${m.bigMoves}")
            KV("Overshoots", "${m.overshoots}")
            KV("Stopped short", "${m.undershoots}")
            KV("Direction changes", "${m.reversals}")
            KV("Jerkiness", "%.2f".format(m.jerk))
        }
        NCard {
            T("Other areas", NX.Text, 16, FontWeight.Bold)
            KV("Crosshair placement", "Not measured")
            KV("Movement and positioning", "Not measured")
            KV("HUD layout", if (prefs.hudJson.isEmpty()) "Not entered" else "${Hud.check(Hud.fromJson(prefs.hudJson), wDp, hDp).efficiency}% efficient")
            KV("Touch consistency", if (touch == null) "No test yet" else "${touch.score.roundToInt()} (from the Touch Analysis pad)")
        }
        T("Most frequent mistakes", NX.Text, 17, FontWeight.Black)
        if (s.mistakes.isEmpty()) NCard { T("Nothing crossed the warning thresholds in this session.", NX.Good, 14) }
        s.mistakes.forEach { MistakeCard(it) }
        NCard {
            T("Improvement", NX.Text, 16, FontWeight.Bold)
            T(if (older == null) "This is your first analysed session, so there is nothing to compare yet." else {
                val d = m.score - older.metrics.score
                "View score ${if (d >= 0) "+" else ""}$d compared with your previous session (${older.metrics.score})."
            }, NX.Muted, 14)
        }
        NCard {
            T("Recommended sensitivity adjustments (estimates)", NX.Text, 16, FontWeight.Bold)
            if (profile == null) {
                T("Create a profile in the Sensitivity Advisor to get numbers based on this session.", NX.Muted, 14)
            } else {
                val res = SensitivityAdvisor.recommend(SensP.fromJson(profile.json), m, db.latest("drag"))
                val changed = res.recs.filter { it.rec != it.cur }
                if (changed.isEmpty()) T("No change suggested for \"${profile.name}\" from this session.", NX.Muted, 14)
                changed.forEach { T("${it.name}: ${it.cur} -> ${it.rec}", NX.Neon, 14, FontWeight.Bold) }
                T("Confidence: ${res.confidence}. Open the Sensitivity Advisor for the reasoning.", NX.Muted, 12)
            }
        }
        NCard {
            T("Next training session", NX.Text, 16, FontWeight.Bold)
            MistakeEngine.plan(s.mistakes + train).forEachIndexed { i, step -> T("${i + 1}. $step", NX.Muted, 14) }
        }
        NButton("DELETE THIS SESSION", Modifier.fillMaxWidth()) { db.deleteSession(s.id); deleted = true }
    }
}

// =============================================================================================
// Settings
// =============================================================================================
@Composable
fun SettingsScreen(prefs: Prefs, back: () -> Unit) {
    var voiceOn by remember { mutableStateOf(prefs.voiceOn) }
    var vol by remember { mutableStateOf(prefs.voiceVolume) }
    var freq by remember { mutableStateOf(prefs.voiceFreq.toString()) }
    var lang by remember { mutableStateOf(prefs.lang) }
    var interval by remember { mutableStateOf(prefs.intervalMs.toFloat()) }
    var saver by remember { mutableStateOf(prefs.batterySaver) }
    var alpha by remember { mutableStateOf(prefs.overlayAlpha) }
    var scale by remember { mutableStateOf(prefs.panelScale) }
    var posReset by remember { mutableStateOf(false) }

    Screen("SETTINGS", back) {
        NCard {
            T("Voice coach", NX.Text, 16, FontWeight.Bold)
            SettingSwitch("Spoken coaching", voiceOn) { voiceOn = it; prefs.voiceOn = it }
            SettingSlider("Volume", vol, 0f..1f, "${(vol * 100).roundToInt()}%") { vol = it; prefs.voiceVolume = it }
            T("How often it may speak", NX.Muted, 13)
            Chips(listOf("1" to "Rarely", "2" to "Normal", "3" to "Often"), freq) { freq = it; prefs.voiceFreq = it.toInt() }
            T("Language", NX.Muted, 13)
            Chips(listOf("en" to "English", "hi" to "Hindi", "ur" to "Roman Urdu"), lang) { lang = it; prefs.lang = it }
            T("Roman Urdu is spoken with the English (India) voice because Android has no Roman Urdu voice. Hindi needs a Hindi voice installed in your phone's text-to-speech settings.", NX.Muted, 12)
        }
        NCard {
            T("Analysis", NX.Text, 16, FontWeight.Bold)
            SettingSlider("Analyse a frame every", interval, 100f..500f, "${interval.roundToInt()} ms") { interval = it; prefs.intervalMs = it.roundToInt() }
            SettingSwitch("Battery saver (never faster than 300 ms)", saver) { saver = it; prefs.batterySaver = it }
        }
        NCard {
            T("Floating coach", NX.Text, 16, FontWeight.Bold)
            SettingSlider("Transparency (higher = more solid)", alpha, 0.3f..1f, "${(alpha * 100).roundToInt()}%") { alpha = it; prefs.overlayAlpha = it }
            SettingSlider("Panel size", scale, 0.8f..1.4f, "${(scale * 100).roundToInt()}%") { scale = it; prefs.panelScale = it }
            NButton(if (posReset) "POSITION RESET" else "RESET BUBBLE POSITION", Modifier.fillMaxWidth()) { prefs.overlayX = 24; prefs.overlayY = 220; posReset = true }
            T("Changes apply the next time you start the Live Coach. Drag the bubble to move it.", NX.Muted, 12)
        }
        NCard {
            T("Privacy", NX.Text, 16, FontWeight.Bold)
            T("While the Live Coach is on, the app reads your screen, shrinks each sampled frame to an 80x45 grayscale grid in memory and measures how your view moves. Frames are never saved, recorded or uploaded, and the app has no internet permission. It never touches game files or memory, never injects touches and never moves your aim. You can stop at any time from the app, the floating panel (X) or the notification.", NX.Muted, 13)
        }
    }
}
