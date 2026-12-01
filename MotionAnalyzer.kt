package com.nexus.coach.analysis

import com.nexus.coach.data.AimMetrics
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

enum class AdviceKey { OVERSHOOT, UNDERSHOOT, BIG, JITTER, STILL, GOOD }

/**
 * Measures how the player's VIEW moves, using only pixels from the screen.
 *
 * What it does: every sampled frame is reduced to an 80x45 grayscale grid. The centre of the grid
 * is block-matched against the previous grid to find how far the picture slid (dx, dy). Runs of
 * movement are grouped into "swings", and swings are compared with the swing that follows them:
 *   - followed by a pull-back in the opposite direction  -> overshoot
 *   - followed by a smaller push in the same direction   -> undershoot (stopped short)
 *
 * What it does NOT do: find enemies, the crosshair, cover or the HUD. Those need a trained
 * vision model, which this project does not include, so nothing here pretends to report them.
 *
 * Limits: whole-pixel steps on an 80-wide grid mean small micro-corrections are invisible, and a
 * very fast flick can exceed the search range and be skipped. Treat results as estimates.
 */
class MotionAnalyzer {
    companion object {
        const val GW = 80
        const val GH = 45
        private const val MIN_SPEED = 12f   // grid px per second; slower counts as "view still"
        private const val BIG_MOVE = 12f    // grid px of total travel = a large swing (15% of width)
        private const val MIN_EVENT = 2f    // ignore swings shorter than this (noise)
        private const val PAIR_GAP = 4      // samples between two swings for them to be "related"
    }

    private class Ev(val dx: Float, val dy: Float, val start: Int, val end: Int) {
        val mag = hyp(dx, dy)
        var over = false
        var under = false
    }

    private var prev: ByteArray? = null
    private var prevT = 0L
    private var samples = 0
    private var active = 0
    private var lastActiveIdx = 0
    private var speedSum = 0.0
    private var peak = 0f
    private var jerkSum = 0.0
    private var jerkN = 0
    private var lastSpeed = 0f
    private var lvx = 0f
    private var lvy = 0f
    private var lastActive = false
    private var reversals = 0
    private var inEv = false
    private var sx = 0f
    private var sy = 0f
    private var evStart = 0
    private var totalEvents = 0
    private var totalBig = 0
    private var totalOver = 0
    private var totalUnder = 0
    private var lastEv: Ev? = null
    private val recent = ArrayDeque<Ev>()   // last 12 swings, for live advice

    /** Called from the capture thread with one grayscale GW x GH frame. */
    @Synchronized
    fun onFrame(cur: ByteArray, t: Long) {
        val p = prev
        prev = cur
        val pt = prevT
        prevT = t
        if (p == null) return
        val dt = (t - pt).coerceAtLeast(1)
        val r = (dt / 25).toInt().coerceIn(6, 12)           // search range grows with sample gap
        val est = estimate(p, cur, r)
        if (est == null) { closeEvent(); lastActive = false; return }   // flat screen or scene cut

        samples++
        val vx = est.first
        val vy = est.second
        val speed = hyp(vx, vy) * 1000f / dt
        if (speed >= MIN_SPEED) {
            active++
            speedSum += speed
            if (speed > peak) peak = speed
            if (lastActive) {
                jerkSum += abs(speed - lastSpeed); jerkN++
                if (vx * lvx + vy * lvy < 0f) { reversals++; closeEvent() }   // direction flipped
            }
            if (!inEv) { inEv = true; sx = 0f; sy = 0f; evStart = samples }
            sx += vx; sy += vy
            lastActiveIdx = samples
            lastActive = true; lastSpeed = speed; lvx = vx; lvy = vy
        } else {
            closeEvent()
            lastActive = false; lastSpeed = 0f
        }
    }

    /** Forget the previous frame (after pause/resume) so a stale frame is never compared. */
    @Synchronized
    fun resetPrev() { prev = null; closeEvent(); lastActive = false }

    @Synchronized
    fun sampleCount(): Int = samples

    private fun closeEvent() {
        if (!inEv) return
        inEv = false
        if (hyp(sx, sy) < MIN_EVENT) return
        val e = Ev(sx, sy, evStart, lastActiveIdx)
        val a = lastEv
        if (a != null && e.start - a.end <= PAIR_GAP && a.mag >= BIG_MOVE) {
            val dot = a.dx * e.dx + a.dy * e.dy
            if (dot < 0f && e.mag >= 0.25f * a.mag) { a.over = true; totalOver++ }
            else if (dot > 0f && e.mag <= 0.5f * a.mag) { a.under = true; totalUnder++ }
        }
        totalEvents++
        if (e.mag >= BIG_MOVE) totalBig++
        lastEv = e
        recent.addLast(e)
        if (recent.size > 12) recent.removeFirst()
    }

    /** Global translation of the central region between two frames, or null if not measurable. */
    private fun estimate(a: ByteArray, b: ByteArray, r: Int): Pair<Float, Float>? {
        val x0 = 14; val x1 = GW - 14; val y0 = 14; val y1 = GH - 14
        var sum = 0; var n = 0
        for (y in y0 until y1 step 2) for (x in x0 until x1 step 2) { sum += b[y * GW + x].toInt() and 255; n++ }
        val mean = sum / n
        var dev = 0
        for (y in y0 until y1 step 2) for (x in x0 until x1 step 2) dev += abs((b[y * GW + x].toInt() and 255) - mean)
        if (dev / n < 3) return null                       // too flat to measure (menu, black screen)

        var best = Int.MAX_VALUE; var bx = 0; var by = 0; var zero = 0
        for (dy in -r..r) for (dx in -r..r) {
            var sad = 0
            for (y in y0 until y1 step 2) for (x in x0 until x1 step 2) {
                sad += abs((a[y * GW + x].toInt() and 255) - (b[(y + dy) * GW + (x + dx)].toInt() and 255))
            }
            if (dx == 0 && dy == 0) zero = sad
            if (sad < best) { best = sad; bx = dx; by = dy }
        }
        if (best / n > 30) return null                     // frames too different: scene cut
        if (zero - best <= zero / 10) return Pair(0f, 0f)  // prefer "no movement" unless clearly better
        return Pair(bx.toFloat(), by.toFloat())
    }

    @Synchronized
    fun metrics(): AimMetrics {
        val avg = if (active > 0) (speedSum / active).toFloat() else 0f
        val jerk = if (jerkN > 0 && avg > 1f) (jerkSum / jerkN).toFloat() / avg else 0f
        val oR = if (totalBig > 0) totalOver.toFloat() / totalBig else 0f
        val uR = if (totalBig > 0) totalUnder.toFloat() / totalBig else 0f
        val revR = if (active > 0) reversals.toFloat() / active else 0f
        // Heuristic 0..100 score: fewer overshoots, short drags, reversals and jerks = higher.
        val score = if (samples < 30 || active < 10) -1 else {
            val pen = 0.35f * oR + 0.15f * uR + 0.25f * min(1f, revR * 2f) + 0.25f * min(1f, jerk / 2f)
            ((1f - pen.coerceIn(0f, 1f)) * 100f).roundToInt()
        }
        return AimMetrics(samples, active, avg, peak, jerk, totalEvents, totalBig, totalOver, totalUnder, reversals, score)
    }

    /** Short advice based on the most recent swings, or null when there is nothing worth saying. */
    @Synchronized
    fun liveAdvice(): AdviceKey? {
        if (recent.size >= 6) {
            val over = recent.count { it.over }
            val under = recent.count { it.under }
            val big = recent.count { it.mag >= BIG_MOVE }
            if (over >= 3) return AdviceKey.OVERSHOOT
            if (under >= 4) return AdviceKey.UNDERSHOOT
            if (big.toFloat() / recent.size >= 0.6f) return AdviceKey.BIG
        }
        val m = metrics()
        if (m.activeSamples >= 40 && m.jerk >= 1.2f) return AdviceKey.JITTER
        if (m.samples >= 60 && m.idleRatio >= 0.85f) return AdviceKey.STILL
        if (recent.size >= 8) return AdviceKey.GOOD
        return null
    }
}
