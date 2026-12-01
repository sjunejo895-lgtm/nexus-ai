package com.nexus.coach.ui

import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.nexus.coach.analysis.Hud
import com.nexus.coach.analysis.HudEl
import com.nexus.coach.analysis.SensP
import com.nexus.coach.analysis.SensResult
import com.nexus.coach.analysis.SensitivityAdvisor
import com.nexus.coach.analysis.hyp
import com.nexus.coach.data.Db
import com.nexus.coach.data.Prefs
import com.nexus.coach.data.ProfileRow
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

// =============================================================================================
// Touch analysis
// Android does not let apps read touches made in other apps, so this pad only sees its own touches.
// =============================================================================================
private class PadState {
    var sx = 0f; var sy = 0f; var lx = 0f; var ly = 0f
    var t0 = 0L; var path = 0f; var w = 1; var h = 1
}

private data class DragStroke(val straight: Float, val path: Float, val durMs: Long, val angle: Float)

private val DIRS = listOf("right", "down-right", "down", "down-left", "left", "up-left", "up", "up-right")

@Composable
fun TouchScreen(db: Db, back: () -> Unit) {
    val pad = remember { PadState() }
    val strokes = remember { mutableStateListOf<DragStroke>() }
    val heat = remember { mutableStateListOf<Int>().apply { repeat(9) { add(0) } } }
    var live by remember { mutableStateOf<Offset?>(null) }
    var msg by remember { mutableStateOf("") }

    val n = strokes.size
    val lengths = strokes.map { it.straight }
    val mean = if (n > 0) lengths.average().toFloat() else 0f
    val sd = if (n > 1) sqrt(lengths.sumOf { ((it - mean) * (it - mean)).toDouble() } / n).toFloat() else 0f
    val cv = if (mean > 0f) sd / mean else 0f
    val eff = if (n > 0) strokes.map { (it.straight / it.path.coerceAtLeast(1f)).coerceIn(0f, 1f) }.average().toFloat() else 0f
    val score = if (n >= 10) (100f * eff * (1f - cv.coerceAtMost(1f))).roundToInt() else -1
    val avgDur = if (n > 0) strokes.map { it.durMs }.average().roundToInt() else 0
    val dirCounts = IntArray(8)
    strokes.forEach { s -> dirCounts[((((s.angle + 360f) % 360f) + 22.5f) / 45f).toInt() % 8]++ }
    val topDir = if (n > 0) DIRS[dirCounts.indices.maxByOrNull { dirCounts[it] } ?: 0] else "-"
    val maxHeat = (heat.maxOrNull() ?: 0).coerceAtLeast(1)

    Screen("TOUCH ANALYSIS", back, scroll = false) {
        NCard {
            T("Drag anywhere on the pad. Ten or more drags give a consistency score.", NX.Muted, 13)
            T("Android does not let apps read touches made inside other apps, Free Fire included. This pad only sees touches on itself.", NX.Red, 12)
        }
        TouchSurface(
            Modifier.fillMaxWidth().height(240.dp),
            onDown = { p, t, sz ->
                pad.sx = p.x; pad.sy = p.y; pad.lx = p.x; pad.ly = p.y; pad.t0 = t; pad.path = 0f
                pad.w = sz.width.coerceAtLeast(1); pad.h = sz.height.coerceAtLeast(1)
                live = p
                val col = (p.x / pad.w * 3).toInt().coerceIn(0, 2)
                val row = (p.y / pad.h * 3).toInt().coerceIn(0, 2)
                heat[row * 3 + col] = heat[row * 3 + col] + 1
            },
            onMove = { p, _, _ ->
                pad.path += hyp(p.x - pad.lx, p.y - pad.ly)
                pad.lx = p.x; pad.ly = p.y
                live = p
            },
            onUp = { p, t, _ ->
                pad.path += hyp(p.x - pad.lx, p.y - pad.ly)
                val dx = p.x - pad.sx
                val dy = p.y - pad.sy
                val straight = hyp(dx, dy)
                if (straight >= 40f) {
                    val angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                    strokes.add(DragStroke(straight, pad.path, t - pad.t0, angle))
                }
                live = null
            }
        ) {
            live?.let { drawCircle(NX.Neon, 18.dp.toPx(), it) }
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            NCard {
                T("Your drags", NX.Text, 16, FontWeight.Bold)
                KV("Drags recorded", "$n")
                KV("Average drag length", if (n > 0) "${mean.roundToInt()} px" else "-")
                KV("Length consistency", if (n > 1) "${((1f - cv.coerceAtMost(1f)) * 100).roundToInt()}%" else "-")
                KV("Path efficiency (1.00 = straight)", if (n > 0) "%.2f".format(eff) else "-")
                KV("Average drag duration", if (n > 0) "$avgDur ms" else "-")
                KV("Most common direction", topDir)
                T(if (n < 10) "Make ${10 - n} more drags to get a score." else "Consistency score: $score / 100", NX.Neon, 15, FontWeight.Bold)
            }
            NCard {
                T("Touch-area frequency", NX.Text, 16, FontWeight.Bold)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (r in 0..2) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (c in 0..2) {
                                val v = heat[r * 3 + c]
                                Box(
                                    Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(8.dp))
                                        .background(NX.Red.copy(alpha = 0.08f + 0.92f * v / maxHeat)),
                                    contentAlignment = Alignment.Center
                                ) { T("$v", NX.Text, 13) }
                            }
                        }
                    }
                }
            }
            NButton("SAVE SCORE TO DASHBOARD", Modifier.fillMaxWidth(), true) {
                msg = if (n >= 10) {
                    db.addTraining(
                        "touch", score.toDouble(),
                        JSONObject().put("n", n).put("cv", cv.toDouble()).put("eff", eff.toDouble())
                            .put("top", topDir).put("heat", JSONArray(heat.toList()))
                    )
                    "Saved. The dashboard now shows this score."
                } else {
                    "Record at least 10 drags first."
                }
            }
            NButton("CLEAR DRAGS AND HEATMAP", Modifier.fillMaxWidth()) {
                strokes.clear()
                for (i in 0..8) { heat[i] = 0 }
                msg = ""
            }
            if (msg.isNotEmpty()) T(msg, NX.Good, 13)
            NCard {
                T("Not measured", NX.Red, 15, FontWeight.Bold)
                T("Thumb comfort and repeated touch patterns inside Free Fire cannot be read by Android for other apps. Use the HUD Analyzer for layout comfort estimates.", NX.Muted, 13)
            }
        }
    }
}

// =============================================================================================
// HUD analyzer. Positions are entered by the player; nothing is changed in the game.
// =============================================================================================
@Composable
fun HudScreen(prefs: Prefs, back: () -> Unit) {
    val ctx = LocalContext.current
    val (wDp, hDp) = remember { screenDp(ctx) }
    var layout by remember { mutableStateOf(Hud.fromJson(prefs.hudJson)) }
    var sel by remember { mutableStateOf("fire") }
    var msg by remember { mutableStateOf("") }
    val cur = layout.first { it.id == sel }
    val rep = Hud.check(layout, wDp, hDp)

    fun edit(f: (HudEl) -> HudEl) {
        layout = layout.map { if (it.id == sel) f(it) else it }
        msg = ""
    }

    Screen("HUD ANALYZER", back) {
        NCard {
            T("Enter where each button sits in Free Fire's landscape HUD, then compare. Until you save your own layout, the starting point is the recommended one.", NX.Muted, 13)
            Canvas(
                Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(Color(0xFF181A20))
            ) {
                val k = size.height / hDp
                Hud.recommended.forEach { r ->
                    drawCircle(
                        NX.Muted, r.dp * k / 2f, Offset(r.x * size.width, r.y * size.height),
                        style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
                    )
                }
                layout.forEach { e ->
                    drawCircle(
                        if (e.id == sel) NX.Neon else NX.Red, e.dp * k / 2f,
                        Offset(e.x * size.width, e.y * size.height)
                    )
                }
            }
            T("Solid = your layout (cyan = selected). Dashed = recommended starting point.", NX.Muted, 12)
        }
        Chips(Hud.recommended.map { it.id to it.label }, sel) { sel = it; msg = "" }
        NCard {
            T("Adjust ${cur.label}", NX.Text, 16, FontWeight.Bold)
            SettingSlider("Left to right (0 = left edge, 1 = right edge)", cur.x, 0f..1f, "%.2f".format(cur.x)) { v ->
                edit { e -> e.copy(x = v) }
            }
            SettingSlider("Top to bottom (0 = top, 1 = bottom)", cur.y, 0f..1f, "%.2f".format(cur.y)) { v ->
                edit { e -> e.copy(y = v) }
            }
            SettingSlider("Button size", cur.dp, 30f..120f, "${cur.dp.roundToInt()} dp") { v ->
                edit { e -> e.copy(dp = v) }
            }
        }
        NCard {
            T("Findings (efficiency ${rep.efficiency}%)", NX.Text, 16, FontWeight.Bold)
            if (rep.findings.isEmpty()) T("No size, reach or spacing problems found for this layout.", NX.Good, 14)
            rep.findings.forEach { T("- $it", NX.Red, 14) }
            T("Reach and spacing limits are rule-of-thumb estimates, not measurements of your phone.", NX.Muted, 12)
        }
        NCard {
            T("Current vs recommended", NX.Text, 16, FontWeight.Bold)
            layout.forEach { e ->
                val r = Hud.recommended.first { it.id == e.id }
                KV(
                    e.label,
                    "x ${"%.2f".format(e.x)}, y ${"%.2f".format(e.y)}, ${e.dp.roundToInt()} dp " +
                        "(rec. ${"%.2f".format(r.x)}, ${"%.2f".format(r.y)}, ${r.dp.roundToInt()} dp)"
                )
            }
        }
        NButton("SAVE MY LAYOUT", Modifier.fillMaxWidth(), true) {
            prefs.hudJson = Hud.toJson(layout)
            msg = "Saved. The dashboard and Mistake Report now use this layout."
        }
        NButton("RESET TO RECOMMENDED", Modifier.fillMaxWidth()) {
            layout = Hud.recommended
            msg = "Reset to the recommended layout (not saved yet)."
        }
        NButton("CLEAR SAVED LAYOUT", Modifier.fillMaxWidth()) {
            prefs.hudJson = ""
            layout = Hud.recommended
            msg = "Saved layout cleared."
        }
        if (msg.isNotEmpty()) T(msg, NX.Good, 13)
    }
}

// =============================================================================================
// Sensitivity advisor. Values come from the player's own settings, measured data and feedback.
// =============================================================================================
private fun initialDraft(db: Db, prefs: Prefs): SensP =
    db.profiles().firstOrNull { it.id == prefs.activeProfile }?.let { SensP.fromJson(it.json) }
        ?: SensP.blank(Build.MODEL)

@Composable
fun SensScreen(db: Db, prefs: Prefs, back: () -> Unit) {
    val dm = LocalContext.current.resources.displayMetrics
    val aim = remember { db.sessions(1).firstOrNull()?.metrics }
    val drag = remember { db.latest("drag") }
    var profiles by remember { mutableStateOf(db.profiles()) }
    var editId by remember { mutableStateOf(prefs.activeProfile) }
    var draft by remember { mutableStateOf(initialDraft(db, prefs)) }
    var result by remember { mutableStateOf<SensResult?>(null) }
    var msg by remember { mutableStateOf("") }
    val info = "%.1f in, %d x %d px".format(
        Math.hypot(dm.widthPixels.toDouble(), dm.heightPixels.toDouble()) / dm.densityDpi,
        dm.widthPixels, dm.heightPixels
    )

    fun load(p: ProfileRow) {
        editId = p.id; draft = SensP.fromJson(p.json); result = null; msg = ""
    }

    fun newProfile() {
        editId = -1L
        draft = SensP.blank(Build.MODEL).copy(name = "Profile ${profiles.size + 1}")
        result = null
    }

    fun setCur(i: Int, v: Int) {
        draft = draft.copy(cur = draft.cur.toMutableList().also { it[i] = v })
        result = null
    }

    Screen("SENSITIVITY ADVISOR", back) {
        NCard {
            T("Estimates only. Every change comes from your own values, measured data or feedback. The advisor never invents numbers, and it gets better as you give feedback.", NX.Muted, 13)
            T("Phone: ${Build.MODEL}  |  Screen: $info", NX.Muted, 12)
            T("Phone and screen size are recorded but do not change the numbers, because no validated formula links them to in-game sensitivity.", NX.Muted, 12)
        }
        NCard {
            T("Profiles", NX.Text, 16, FontWeight.Bold)
            if (profiles.isNotEmpty()) {
                Chips(profiles.map { it.id.toString() to it.name }, editId.toString()) { id ->
                    profiles.firstOrNull { it.id.toString() == id }?.let { load(it) }
                }
            }
            NButton("NEW PROFILE", Modifier.fillMaxWidth()) { newProfile(); msg = "" }
        }
        NCard {
            OutlinedTextField(
                value = draft.name, onValueChange = { draft = draft.copy(name = it) },
                label = { Text("Profile name") }, singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = draft.phone, onValueChange = { draft = draft.copy(phone = it) },
                label = { Text("Phone model") }, singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            T("Playstyle (a preference, not evidence)", NX.Muted, 13)
            Chips(
                listOf("Balanced" to "Balanced", "Rusher" to "Rusher", "Sniper" to "Sniper"), draft.playstyle
            ) { draft = draft.copy(playstyle = it); result = null }
            T("Your current in-game values (copy them from Free Fire's sensitivity settings)", NX.Muted, 13)
            SensP.NAMES.forEachIndexed { i, label ->
                SettingSlider(label, draft.cur[i].toFloat(), 1f..100f, "${draft.cur[i]}") { v -> setCur(i, v.roundToInt()) }
            }
        }
        NCard {
            T("Gameplay data used", NX.Text, 16, FontWeight.Bold)
            T(
                if (aim != null && aim.bigMoves >= 8)
                    "Latest live session: ${aim.bigMoves} large swings, ${aim.overshoots} overshoots, ${aim.undershoots} short drags."
                else "No usable live session yet (needs at least 8 large swings).",
                NX.Muted, 13
            )
            T(
                if (drag != null) "Drag training: landing bias ${"%.1f".format(drag.detail.optDouble("biasPct", 0.0))}% (plus means past the target)."
                else "No drag training yet.",
                NX.Muted, 13
            )
        }
        NButton("GET RECOMMENDATION", Modifier.fillMaxWidth(), true) {
            result = SensitivityAdvisor.recommend(draft, aim, drag)
            msg = ""
        }
        result?.let { res ->
            NCard {
                T("Confidence: ${res.confidence}", NX.Neon, 16, FontWeight.Bold)
                T(res.confidenceWhy, NX.Muted, 12)
                res.recs.forEach { r ->
                    T("${r.name}: ${r.cur} -> ${r.rec}", if (r.rec != r.cur) NX.Text else NX.Muted, 15, FontWeight.Bold)
                    T(r.why, NX.Muted, 12)
                }
                NButton("APPLY RECOMMENDATION", Modifier.fillMaxWidth()) {
                    draft = draft.copy(prev = draft.cur, cur = res.recs.map { it.rec }, fbAdj = 0)
                    result = null
                    msg = "Applied. Use Restore previous to go back."
                }
            }
        }
        NCard {
            T("How to test", NX.Text, 16, FontWeight.Bold)
            T("1. Set the values in Free Fire's sensitivity settings.", NX.Muted, 13)
            T("2. Play 10 minutes in the training ground, aiming at a fixed target from a fixed distance.", NX.Muted, 13)
            T("3. Come back and tap the feedback that matches how it felt.", NX.Muted, 13)
            T("Feedback so far: ${draft.fbN}", NX.Muted, 12)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NButton("TOO FAST", Modifier.weight(1f)) {
                draft = draft.copy(fbAdj = draft.fbAdj - 3, fbN = draft.fbN + 1)
                result = null
                msg = "Noted. Lower values a little."
            }
            NButton("JUST RIGHT", Modifier.weight(1f)) {
                draft = draft.copy(fbN = draft.fbN + 1)
                msg = "Noted."
            }
            NButton("TOO SLOW", Modifier.weight(1f)) {
                draft = draft.copy(fbAdj = draft.fbAdj + 3, fbN = draft.fbN + 1)
                result = null
                msg = "Noted. Raise values a little."
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NButton("SAVE PROFILE", Modifier.weight(1f), true) {
                val id = db.saveProfile(editId, draft.name.ifBlank { "Profile" }, draft.toJson())
                editId = id
                prefs.activeProfile = id
                profiles = db.profiles()
                msg = "Profile saved and set as active."
            }
            NButton("RESTORE PREVIOUS", Modifier.weight(1f)) {
                if (draft.prev.size == 6) {
                    draft = draft.copy(cur = draft.prev, fbAdj = 0)
                    result = null
                    msg = "Restored the values from before the last applied recommendation."
                } else {
                    msg = "No previous values yet."
                }
            }
        }
        if (editId > 0) {
            NButton("DELETE THIS PROFILE", Modifier.fillMaxWidth()) {
                db.deleteProfile(editId)
                if (prefs.activeProfile == editId) prefs.activeProfile = -1L
                profiles = db.profiles()
                newProfile()
                msg = "Profile deleted."
            }
        }
        if (msg.isNotEmpty()) T(msg, NX.Good, 13)
    }
}

// =============================================================================================
// Training mode. Drag, reaction and tracking are measured inside the app. Other practice is
// self-logged and is labelled that way everywhere.
// =============================================================================================
@Composable
fun TrainScreen(db: Db, back: () -> Unit) {
    var mode by remember { mutableStateOf("drag") }
    var version by remember { mutableStateOf(0) }
    val bump: () -> Unit = { version++ }

    Screen("TRAINING MODE", back, scroll = false) {
        Chips(
            listOf("drag" to "Drag", "reaction" to "Reaction", "track" to "Tracking", "practice" to "Self practice"), mode
        ) { mode = it }
        when (mode) {
            "drag" -> DragDrill(db, bump)
            "reaction" -> ReactionDrill(db, bump)
            "track" -> TrackDrill(db, bump)
            else -> SelfPractice(db, bump)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Progress(db, version)
        }
    }
}

@Composable
private fun DragDrill(db: Db, saved: () -> Unit) {
    val total = 10
    var running by remember { mutableStateOf(false) }
    var round by remember { mutableStateOf(0) }
    var target by remember { mutableStateOf(Offset(0.5f, 0.5f)) }   // 0..1 of the pad
    var down by remember { mutableStateOf<Offset?>(null) }
    var errs by remember { mutableStateOf(listOf<Pair<Float, Float>>()) }
    var status by remember { mutableStateOf("Press START. Drag from anywhere to the red circle and lift your finger on it.") }

    fun place() {
        target = Offset(0.12f + Random.nextFloat() * 0.76f, 0.15f + Random.nextFloat() * 0.7f)
    }

    NCard {
        T(status, NX.Text, 14)
        if (running) T("Drag ${round + 1} of $total", NX.Neon, 15, FontWeight.Bold)
        if (!running) {
            NButton("START", Modifier.fillMaxWidth(), true) {
                running = true; round = 0; errs = emptyList(); place()
                status = "Drag to the red circle."
            }
        }
    }
    TouchSurface(
        Modifier.fillMaxWidth().height(240.dp),
        onDown = { p, _, _ -> down = p },
        onUp = { p, _, sz ->
            val d = down
            down = null
            if (running && d != null) {
                val w = sz.width.coerceAtLeast(1).toFloat()
                val h = sz.height.coerceAtLeast(1).toFloat()
                val tx = target.x * w
                val ty = target.y * h
                val dx = tx - d.x
                val dy = ty - d.y
                val len = hyp(dx, dy)
                if (len < 0.15f * w) {
                    status = "Too short. Drag toward the red circle."
                } else {
                    val ex = p.x - tx
                    val ey = p.y - ty
                    val err = hyp(ex, ey) / w * 100f
                    val bias = (ex * dx + ey * dy) / len / w * 100f   // plus = past the target
                    errs = errs + (err to bias)
                    round++
                    if (round >= total) {
                        val e = errs.map { it.first }.average().toFloat()
                        val b = errs.map { it.second }.average().toFloat()
                        db.addTraining(
                            "drag", (100f - e * 4f).coerceIn(0f, 100f).toDouble(),
                            JSONObject().put("rounds", total).put("errPct", e.toDouble()).put("biasPct", b.toDouble())
                        )
                        saved()
                        running = false
                        status = "Done. Average miss ${"%.1f".format(e)}% of pad width. Bias ${"%.1f".format(b)}% (plus means past the target)."
                    } else {
                        place()
                        status = "Good. Next target."
                    }
                }
            }
        }
    ) {
        if (running) drawCircle(NX.Red, 22.dp.toPx(), Offset(target.x * size.width, target.y * size.height))
    }
}

@Composable
private fun ReactionDrill(db: Db, saved: () -> Unit) {
    val total = 5
    var phase by remember { mutableStateOf("idle") }     // idle | wait | go
    var shownAt by remember { mutableStateOf(0L) }
    var times by remember { mutableStateOf(listOf<Long>()) }
    var status by remember { mutableStateOf("Press START. Wait for the red screen, then tap the pad as fast as you can. Five valid reactions.") }

    LaunchedEffect(phase) {
        if (phase == "wait") {
            delay(Random.nextLong(900L, 2200L))
            shownAt = SystemClock.uptimeMillis()
            phase = "go"
        }
    }

    NCard {
        T(status, NX.Text, 14)
        if (phase == "wait") T("Wait...", NX.Muted, 15)
        if (times.isNotEmpty()) T("Last: ${times.last()} ms   |   Rounds: ${times.size} of $total", NX.Neon, 14, FontWeight.Bold)
        if (phase == "idle") {
            NButton("START", Modifier.fillMaxWidth(), true) {
                times = emptyList(); phase = "wait"; status = "Wait for the red screen..."
            }
        }
    }
    TouchSurface(
        Modifier.fillMaxWidth().height(240.dp),
        onDown = { _, t, _ ->
            when (phase) {
                "wait" -> {
                    phase = "idle"
                    status = "Too early. Not counted. Press START to try again."
                }
                "go" -> {
                    val list = times + (t - shownAt)
                    times = list
                    if (list.size >= total) {
                        val avg = list.average()
                        db.addTraining(
                            "reaction", (100.0 - (avg - 200.0) / 5.0).coerceIn(0.0, 100.0),
                            JSONObject().put("rounds", total).put("avgMs", avg)
                        )
                        saved()
                        phase = "idle"
                        status = "Average reaction ${avg.roundToInt()} ms saved."
                    } else {
                        phase = "wait"
                        status = "Good. Wait for the next one."
                    }
                }
                else -> {}
            }
        }
    ) {
        if (phase == "go") drawRect(NX.Red)
    }
}

@Composable
private fun TrackDrill(db: Db, saved: () -> Unit) {
    var running by remember { mutableStateOf(false) }
    var dot by remember { mutableStateOf(Offset(0.5f, 0.5f)) }   // 0..1 of the pad
    var finger by remember { mutableStateOf<Offset?>(null) }      // 0..1 of the pad
    var pad by remember { mutableStateOf(IntSize(1, 1)) }
    var left by remember { mutableStateOf(15) }
    var status by remember { mutableStateOf("Press START. Keep your finger on the moving dot for 15 seconds.") }

    fun track(p: Offset, sz: IntSize) {
        pad = sz
        finger = Offset(p.x / sz.width.coerceAtLeast(1), p.y / sz.height.coerceAtLeast(1))
    }

    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var t0 = -1L
        var elapsed = 0.0
        var sum = 0.0
        var n = 0
        while (elapsed < 15.0) {
            withFrameNanos { now ->
                if (t0 < 0L) t0 = now
                elapsed = (now - t0) / 1e9
                dot = Offset(
                    (0.5 + 0.35 * sin(2 * PI * 0.25 * elapsed)).toFloat(),
                    (0.5 + 0.28 * sin(2 * PI * 0.4 * elapsed + 1.0)).toFloat()
                )
                left = (15.0 - elapsed).toInt().coerceAtLeast(0)
                val f = finger
                if (f != null) {
                    val w = pad.width.toFloat()
                    val h = pad.height.toFloat()
                    sum += hyp((f.x - dot.x) * w, (f.y - dot.y) * h) / w * 100f
                    n++
                }
            }
        }
        running = false
        if (n >= 30) {
            val e = sum / n
            db.addTraining(
                "track", (100.0 - e * 4.0).coerceIn(0.0, 100.0),
                JSONObject().put("errPct", e).put("seconds", 15)
            )
            saved()
            status = "Saved. Average gap ${"%.1f".format(e)}% of pad width."
        } else {
            status = "Not enough finger time on the dot. Try again."
        }
    }

    NCard {
        T(status, NX.Text, 14)
        if (running) T("Time left: $left s", NX.Neon, 15, FontWeight.Bold)
        if (!running) {
            NButton("START", Modifier.fillMaxWidth(), true) {
                dot = Offset(0.5f, 0.5f); finger = null; left = 15
                status = "Hold your finger on the dot..."
                running = true
            }
        }
    }
    TouchSurface(
        Modifier.fillMaxWidth().height(240.dp),
        onDown = { p, _, sz -> track(p, sz) },
        onMove = { p, _, sz -> track(p, sz) },
        onUp = { _, _, _ -> finger = null }
    ) {
        if (running) {
            drawCircle(NX.Neon, 16.dp.toPx(), Offset(dot.x * size.width, dot.y * size.height))
            finger?.let { drawCircle(NX.Muted, 8.dp.toPx(), Offset(it.x * size.width, it.y * size.height)) }
        }
    }
}

@Composable
private fun SelfPractice(db: Db, saved: () -> Unit) {
    val items = listOf(
        "Control familiarity: 3 rounds on the Free Fire training ground with your current HUD",
        "Movement: 5 minutes of strafing and crouching drills in the training ground",
        "Positioning: review one map spot where you lose fights and note a safer angle"
    )
    var note by remember { mutableStateOf("") }
    NCard {
        T("Self practice (self-logged, not measured)", NX.Text, 16, FontWeight.Bold)
        T("These cannot be measured from your screen without a trained vision model, so the app only records that you did them.", NX.Muted, 12)
        items.forEach { item ->
            T(item, NX.Muted, 13)
            NButton("LOG IT", Modifier.fillMaxWidth()) {
                db.addTraining("practice", 0.0, JSONObject().put("task", item))
                saved()
                note = "Logged: ${item.substringBefore(':')}"
            }
        }
        if (note.isNotEmpty()) T(note, NX.Good, 13)
    }
}

@Composable
private fun Progress(db: Db, version: Int) {
    val types = listOf("drag" to "Drag precision", "reaction" to "Reaction", "track" to "Tracking")
    NCard {
        T("Your progress over time", NX.Text, 16, FontWeight.Bold)
        types.forEach { (key, label) ->
            val rows = remember(version, key) { db.training(key, 10) }
            T(label, NX.Muted, 13)
            Spark(rows.reversed().map { it.score.toFloat() })
            T(
                if (rows.isEmpty()) "No results yet."
                else "Latest score: ${"%.0f".format(rows.first().score)}  |  Results shown: ${rows.size}",
                NX.Text, 13
            )
        }
        T("Scores run 0-100; higher is better. Reaction score drops as average reaction rises above 200 ms.", NX.Muted, 12)
        T("Self-logged practice entries: ${remember(version) { db.training("practice", 50).size }} (not measured)", NX.Muted, 12)
    }
}
