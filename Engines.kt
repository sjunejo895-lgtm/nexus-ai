package com.nexus.coach.analysis

import com.nexus.coach.data.AimMetrics
import com.nexus.coach.data.Db
import com.nexus.coach.data.Mistake
import com.nexus.coach.data.Prefs
import com.nexus.coach.data.TrainingRecord
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.min
import kotlin.math.roundToInt

// =============================================================================================
// Advice text (English, Hindi, Roman Urdu)
// =============================================================================================
object Advice {
    fun text(k: AdviceKey, lang: String): String = when (k) {
        AdviceKey.OVERSHOOT -> when (lang) {
            "hi" -> "आप अक्सर टारगेट से आगे निकलकर वापस खींचते हैं। ड्रैग के अंत में धीमे हो जाएं।"
            "ur" -> "Aap aksar target se aage nikal kar wapas kheenchte hain. Drag ke aakhir mein dheere ho jayen."
            else -> "You often swing past your target and pull back. Slow down at the end of a drag."
        }
        AdviceKey.UNDERSHOOT -> when (lang) {
            "hi" -> "आपके ड्रैग अक्सर कम पड़ते हैं और दोबारा खींचना पड़ता है। एक भरोसेमंद ड्रैग करें।"
            "ur" -> "Aap ke drags aksar kam reh jate hain aur dobara kheenchna parta hai. Ek pur-aitemaad drag karein."
            else -> "Your drags often stop short and need a second push. Try one confident drag."
        }
        AdviceKey.BIG -> when (lang) {
            "hi" -> "आपके एम करेक्शन बहुत बड़े लग रहे हैं। छोटे ड्रैग इस्तेमाल करें।"
            "ur" -> "Aap ke aim corrections bohat bade lag rahe hain. Chhote drags istemal karein."
            else -> "Your aim corrections look too large. Try smaller drags."
        }
        AdviceKey.JITTER -> when (lang) {
            "hi" -> "आपका व्यू मूवमेंट झटकेदार है। चिकने और स्थिर ड्रैग करें।"
            "ur" -> "Aap ki view movement jhatkedar hai. Zyada smooth aur steady drags karein."
            else -> "Your view movement is jerky. Try smoother, steadier drags."
        }
        AdviceKey.STILL -> when (lang) {
            "hi" -> "आपका व्यू बहुत कम हिला है। आसपास स्कैन करते रहें।"
            "ur" -> "Aap ka view bohat kam hila hai. Aas paas scan karte rahein."
            else -> "Your view has barely moved. Keep scanning your surroundings."
        }
        AdviceKey.GOOD -> when (lang) {
            "hi" -> "बहुत बढ़िया और स्थिर। ऐसे ही जारी रखें।"
            "ur" -> "Bohat acha aur steady. Aise hi jari rakhein."
            else -> "Nice and steady. Keep it up."
        }
    }
}

// =============================================================================================
// Mistake detection. Only rules that can be backed by something measured are included.
// =============================================================================================
object MistakeEngine {
    private fun sev(x: Float) = x.roundToInt().coerceIn(1, 10)
    private fun pct(x: Float) = (x * 100).roundToInt()

    /** Mistakes backed by live-session view-movement measurements. */
    fun fromAim(m: AimMetrics): List<Mistake> {
        val out = ArrayList<Mistake>()
        if (m.score < 0) return out
        val big = m.bigMoves
        if (big >= 5) {
            val o = m.overshoots.toFloat() / big
            if (o >= 0.25f) out += Mistake(
                "Overshooting your view swings",
                "${m.overshoots} of $big large view swings were followed by a pull-back in the opposite direction within about half a second.",
                "Swinging past where you wanted to look forces a second correction before you can fire accurately, which costs time.",
                "Slow your thumb as it nears the end of a drag and stop on the spot instead of past it.",
                "Training mode > Drag precision: aim for a landing bias under 6%.",
                sev(3 + o * 10)
            )
            val u = m.undershoots.toFloat() / big
            if (u >= 0.30f) out += Mistake(
                "Drags stopping short",
                "${m.undershoots} of $big large swings were followed by a smaller push in the same direction.",
                "Needing a second push to finish a turn adds delay and makes your aim steppy.",
                "Commit to one confident drag, or raise the sensitivity a little (see Sensitivity Advisor).",
                "Training mode > Drag precision: aim for an average miss under 8% of screen width.",
                sev(3 + u * 8)
            )
        }
        val rev = if (m.activeSamples > 0) m.reversals.toFloat() / m.activeSamples else 0f
        if (m.activeSamples >= 30 && rev >= 0.15f) out += Mistake(
            "Too many direction changes",
            "Your view changed direction on ${pct(rev)}% of the moments it was moving.",
            "Frequent reversals mean you are chasing the target instead of settling on it.",
            "Make one smooth move toward the target, then hold still before any small correction.",
            "Training mode > Tracking: keep your finger on the moving dot and aim for under 7% error.",
            sev(3 + rev * 15)
        )
        if (m.activeSamples >= 30 && m.jerk >= 1.2f) out += Mistake(
            "Jerky view movement",
            "Your view speed changed abruptly (jerk index ${"%.1f".format(m.jerk)}; above 1.2 counts as jerky).",
            "Sudden speed changes make small targets hard to land on.",
            "Start and finish each drag gradually instead of snapping your thumb.",
            "Training mode > Tracking, two rounds in a row.",
            sev(3 + (m.jerk - 1.2f) * 4)
        )
        if (m.events >= 10 && big.toFloat() / m.events >= 0.6f) out += Mistake(
            "Mostly large view swings",
            "${pct(big.toFloat() / m.events)}% of your view movements were large swings.",
            "Most fights need small, precise movements; large swings make fine aim hard.",
            "Use small drags for fine aim and keep big swings for turning around.",
            "Training mode > Drag precision with a calm, short drag each round.",
            sev(3 + big.toFloat() / m.events * 4)
        )
        if (m.samples >= 60 && m.idleRatio >= 0.85f) out += Mistake(
            "View barely moved",
            "Your view stayed almost still for ${pct(m.idleRatio)}% of the session.",
            "Fine while waiting or healing, but in a fight a still view can mean you are not scanning or tracking.",
            "Scan your surroundings regularly when moving between positions.",
            "Training mode > Tracking: one round.",
            2
        )
        return out.sortedByDescending { it.severity }
    }

    /** Mistakes backed by the player's in-app training results. */
    fun fromTraining(db: Db): List<Mistake> {
        val out = ArrayList<Mistake>()
        db.latest("reaction")?.let { r ->
            val ms = r.detail.optDouble("avgMs", 0.0)
            if (ms > 350) out += Mistake(
                "Slow reaction time",
                "Average reaction in the training test was ${ms.roundToInt()} ms.",
                "Slower reactions mean you lose the first shot in close fights.",
                "Keep your firing thumb relaxed and ready; do not wait with a stiff hand.",
                "Training mode > Reaction: 5 rounds daily, aim for under 300 ms.",
                sev(3 + ((ms - 350) / 60).toFloat())
            )
        }
        db.latest("drag")?.let { r ->
            val err = r.detail.optDouble("errPct", 0.0)
            val bias = r.detail.optDouble("biasPct", 0.0)
            if (err > 8) out += Mistake(
                "Drags land away from the target",
                "In the drag test you missed by ${"%.1f".format(err)}% of the screen width on average.",
                "Missing by this much means extra corrections in a real fight.",
                "Look at the target, drag at a steady speed, and lift your thumb as you arrive.",
                "Training mode > Drag precision: aim for under 8%.",
                sev(3 + ((err - 8) / 2).toFloat())
            )
            if (bias > 6) out += Mistake(
                "Drags go past the target (training)",
                "In the drag test you landed ${"%.1f".format(bias)}% beyond the target on average.",
                "Overshooting is a sign the sensitivity or your stopping habit is too fast.",
                "Slow down near the end of the drag; check the Sensitivity Advisor.",
                "Training mode > Drag precision, bias under 6%.",
                sev(3 + ((bias - 6) / 2).toFloat())
            )
            if (bias < -6) out += Mistake(
                "Drags fall short of the target (training)",
                "In the drag test you landed ${"%.1f".format(-bias)}% short of the target on average.",
                "Falling short means a second push every time.",
                "Drag a little further or raise sensitivity slightly.",
                "Training mode > Drag precision, bias between -6% and 6%.",
                sev(3 + ((-bias - 6) / 2).toFloat())
            )
        }
        db.latest("track")?.let { r ->
            val err = r.detail.optDouble("errPct", 0.0)
            if (err > 7) out += Mistake(
                "Hard to keep up with a moving target",
                "In the tracking test your finger was ${"%.1f".format(err)}% of the screen width away from the dot on average.",
                "Poor tracking makes moving enemies hard to follow.",
                "Move with the target using smooth, small adjustments instead of jumps.",
                "Training mode > Tracking: aim for under 7%.",
                sev(3 + ((err - 7) / 2).toFloat())
            )
        }
        return out
    }

    fun fromHud(prefs: Prefs, wDp: Float, hDp: Float): List<Mistake> {
        if (prefs.hudJson.isEmpty()) return emptyList()
        return Hud.check(Hud.fromJson(prefs.hudJson), wDp, hDp).findings.map {
            Mistake(
                "Control layout issue", it,
                "Controls that are small, hard to reach or crowded cause missed or accidental presses.",
                "Adjust it as shown in the HUD Analyzer diagram, then change it in Free Fire's HUD settings.",
                "Control familiarity: play 3 training-ground rounds after changing the layout.", 3
            )
        }
    }

    fun plan(all: List<Mistake>): List<String> {
        val top = all.sortedByDescending { it.severity }.map { it.exercise }.distinct().take(3)
        val base = top.ifEmpty {
            listOf("Training mode > Tracking: one round", "Training mode > Drag precision: one round", "Training mode > Reaction: one round")
        }
        return base + "Play 2-3 matches with the live coach on and compare your score with this session."
    }
}

// =============================================================================================
// HUD layout
// =============================================================================================
data class HudEl(val id: String, val label: String, val x: Float, val y: Float, val dp: Float)
data class HudReport(val findings: List<String>, val efficiency: Int)

object Hud {
    /**
     * Ergonomic STARTING layout for a landscape phone held with two thumbs. These positions are a
     * heuristic (thumb-reach and touch-size guidance), not an official or proven "best" layout.
     * x and y are fractions of the landscape screen; dp is the button diameter.
     */
    val recommended = listOf(
        HudEl("fire", "Fire", .87f, .60f, 72f),
        HudEl("scope", "Scope", .78f, .46f, 52f),
        HudEl("jump", "Jump", .94f, .42f, 48f),
        HudEl("crouch", "Crouch", .82f, .80f, 48f),
        HudEl("reload", "Reload", .70f, .66f, 44f),
        HudEl("grenade", "Grenade", .72f, .30f, 40f),
        HudEl("joystick", "Joystick", .14f, .70f, 110f)
    )
    private val minDp = mapOf("fire" to 56f, "scope" to 40f, "jump" to 40f, "crouch" to 40f, "reload" to 36f, "grenade" to 36f, "joystick" to 90f)

    fun toJson(l: List<HudEl>): String {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("id", it.id).put("x", it.x.toDouble()).put("y", it.y.toDouble()).put("dp", it.dp.toDouble())) }
        return a.toString()
    }

    fun fromJson(s: String?): List<HudEl> {
        if (s.isNullOrEmpty()) return recommended
        val a = JSONArray(s)
        return recommended.map { r ->
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                if (o.optString("id") == r.id) return@map HudEl(r.id, r.label, o.optDouble("x", r.x.toDouble()).toFloat(), o.optDouble("y", r.y.toDouble()).toFloat(), o.optDouble("dp", r.dp.toDouble()).toFloat())
            }
            r
        }
    }

    /** Checks size, thumb reach and spacing. wDp/hDp are the landscape screen size in dp. */
    fun check(l: List<HudEl>, wDp: Float, hDp: Float): HudReport {
        val f = ArrayList<String>()
        var total = 0
        for (e in l) {
            total += 2
            val mn = minDp[e.id] ?: 36f
            if (e.dp < mn) f += "${e.label} is small (${e.dp.roundToInt()} dp, about ${(e.dp * 0.159f).roundToInt()} mm). Try at least ${mn.roundToInt()} dp."
            val ax = if (e.x > 0.5f) wDp else 0f
            val reach = hyp(e.x * wDp - ax, e.y * hDp - hDp)
            val limit = if (e.id == "fire") 0.55f * hDp else 0.75f * hDp
            if (reach > limit) f += "${e.label} is far from your thumb (${reach.roundToInt()} dp from the corner; comfortable limit about ${limit.roundToInt()} dp). Move it closer to the bottom corner."
        }
        for (i in l.indices) for (j in i + 1 until l.size) {
            val a = l[i]; val b = l[j]
            if ((a.x > 0.5f) != (b.x > 0.5f)) continue
            total++
            val gap = hyp((a.x - b.x) * wDp, (a.y - b.y) * hDp) - (a.dp + b.dp) / 2f
            if (gap < 8f) f += "${a.label} and ${b.label} are ${if (gap < 0) "overlapping" else "only ${gap.roundToInt()} dp apart"}. Leave at least 8 dp to avoid accidental presses."
        }
        return HudReport(f, if (total == 0) 100 else ((total - f.size).coerceAtLeast(0) * 100f / total).roundToInt())
    }
}

// =============================================================================================
// Sensitivity advisor (rule-based; shows its reasoning; improves with feedback)
// =============================================================================================
data class SensP(
    val name: String, val cur: List<Int>, val prev: List<Int>,
    val fbAdj: Int, val fbCount: Int, val playstyle: String, val phone: String
) {
    fun toJson(): JSONObject = JSONObject().put("name", name).put("cur", JSONArray(cur)).put("prev", JSONArray(prev))
        .put("fb", fbAdj).put("fbN", fbCount).put("style", playstyle).put("phone", phone)

    companion object {
        val NAMES = listOf("General", "Red Dot", "2x Scope", "4x Scope", "Sniper Scope", "Free Look")
        fun blank(phone: String) = SensP("Profile 1", List(6) { 50 }, List(6) { 50 }, 0, 0, "Balanced", phone)
        fun fromJson(j: JSONObject): SensP {
            fun arr(k: String): List<Int> = j.optJSONArray(k)?.let { a -> List(6) { i -> a.optInt(i, 50) } } ?: List(6) { 50 }
            return SensP(j.optString("name", "Profile"), arr("cur"), arr("prev"), j.optInt("fb"), j.optInt("fbN"), j.optString("style", "Balanced"), j.optString("phone", ""))
        }
    }
}

data class SensRec(val name: String, val cur: Int, val rec: Int, val why: String)
data class SensResult(val recs: List<SensRec>, val confidence: String, val confidenceWhy: String, val evidence: List<String>)

object SensitivityAdvisor {
    /**
     * rec = current + evidenceDelta + playstyleOffset + feedbackAdjustment.
     *  - evidenceDelta comes from measured overshoot/undershoot (live session) and drag-test bias.
     *  - playstyleOffset is a small fixed nudge (+/-3) and is only a preference, not evidence.
     *  - feedbackAdjustment is the sum of the user's "too fast / too slow" taps (3 points each).
     * Phone model, resolution and size are recorded for the user but there is no validated formula
     * linking them to in-game sensitivity, so they do not change the numbers.
     */
    fun recommend(p: SensP, aim: AimMetrics?, drag: TrainingRecord?): SensResult {
        var tSum = 0f; var wSum = 0f; var pts = 0
        val ev = ArrayList<String>()
        if (aim != null && aim.bigMoves >= 8) {
            val t1 = ((aim.overshoots - aim.undershoots).toFloat() / aim.bigMoves * 2.5f).coerceIn(-1f, 1f)
            val w = min(1f, aim.bigMoves / 30f)
            tSum += t1 * w; wSum += w
            pts += if (aim.bigMoves >= 30) 2 else 1
            ev += "Live session: ${aim.overshoots} overshoots and ${aim.undershoots} short drags in ${aim.bigMoves} large swings."
        }
        if (drag != null && drag.detail.optInt("rounds", 0) >= 6) {
            val b = drag.detail.optDouble("biasPct", 0.0).toFloat()
            tSum += (b / 15f).coerceIn(-1f, 1f); wSum += 1f; pts += 1
            ev += "Drag training: average landing bias ${"%.1f".format(b)}% (positive means past the target)."
        }
        val t = if (wSum > 0f) tSum / wSum else 0f   // +1 = too fast, -1 = too slow

        val off = IntArray(6)
        when (p.playstyle) {
            "Rusher" -> { off[0] = 3; off[1] = 3 }
            "Sniper" -> { off[0] = -2; off[3] = 3; off[4] = 3 }
        }
        val recs = SensP.NAMES.mapIndexed { i, name ->
            val d = when {
                i <= 2 -> -(t * 8f).roundToInt()
                i <= 4 -> -(t * 5f).roundToInt()
                else -> 0
            }
            val fb = if (i < 5) p.fbAdj else 0
            val rec = (p.cur[i] + d + off[i] + fb).coerceIn(1, 100)
            val why = ArrayList<String>()
            if (d != 0) why += "Measured tendency to ${if (t > 0) "overshoot" else "stop short"} suggests ${if (d < 0) "lowering" else "raising"} by ${kotlin.math.abs(d)}."
            if (off[i] != 0) why += "${p.playstyle} playstyle nudge of ${if (off[i] > 0) "+" else ""}${off[i]} (a preference, not evidence)."
            if (fb != 0) why += "Your test feedback moved this by ${if (fb > 0) "+" else ""}$fb."
            if (i == 5 && why.isEmpty()) why += "No measurement covers Free Look yet; change it only from your own feedback."
            if (why.isEmpty()) why += "No evidence yet that this setting is off, so no change."
            SensRec(name, p.cur[i], rec, why.joinToString(" "))
        }
        val total = pts + if (p.fbCount >= 2) 1 else 0
        val conf = when { total <= 1 -> "Low"; total <= 3 -> "Medium"; else -> "High" }
        val why = (if (ev.isEmpty()) "no gameplay or drag data yet (playstyle only)" else ev.joinToString(" "))
        return SensResult(recs, conf, "Based on: $why Feedback tests so far: ${p.fbCount}.", ev)
    }
}
