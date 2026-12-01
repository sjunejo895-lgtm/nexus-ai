package com.nexus.coach.data

import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

/** One coaching finding. Every field the spec asks for is present. */
data class Mistake(
    val title: String,
    val observation: String,   // visual evidence actually measured
    val why: String,
    val fix: String,
    val exercise: String,
    val severity: Int          // 1..10
)

/** Measurements derived from view-movement analysis of captured frames. */
data class AimMetrics(
    val samples: Int, val activeSamples: Int, val avgSpeed: Float, val peakSpeed: Float,
    val jerk: Float, val events: Int, val bigMoves: Int, val overshoots: Int,
    val undershoots: Int, val reversals: Int,
    val score: Int            // 0..100, or -1 when there was not enough data
) {
    val idleRatio: Float get() = if (samples == 0) 0f else 1f - activeSamples.toFloat() / samples
}

data class SessionRecord(
    val id: Long, val startMs: Long, val durationSec: Int,
    val metrics: AimMetrics, val mistakes: List<Mistake>
)

data class TrainingRecord(val id: Long, val ts: Long, val type: String, val score: Double, val detail: JSONObject)
data class ProfileRow(val id: Long, val name: String, val json: JSONObject)

fun metricsToJson(m: AimMetrics) = JSONObject()
    .put("samples", m.samples).put("active", m.activeSamples)
    .put("avg", m.avgSpeed.toDouble()).put("peak", m.peakSpeed.toDouble()).put("jerk", m.jerk.toDouble())
    .put("events", m.events).put("big", m.bigMoves).put("over", m.overshoots)
    .put("under", m.undershoots).put("rev", m.reversals).put("score", m.score)

fun jsonToMetrics(j: JSONObject) = AimMetrics(
    j.optInt("samples"), j.optInt("active"), j.optDouble("avg").toFloat(), j.optDouble("peak").toFloat(),
    j.optDouble("jerk").toFloat(), j.optInt("events"), j.optInt("big"), j.optInt("over"),
    j.optInt("under"), j.optInt("rev"), j.optInt("score", -1)
)

private fun mistakesToJson(l: List<Mistake>): JSONArray {
    val a = JSONArray()
    l.forEach {
        a.put(
            JSONObject().put("t", it.title).put("o", it.observation).put("w", it.why)
                .put("f", it.fix).put("e", it.exercise).put("s", it.severity)
        )
    }
    return a
}

private fun jsonToMistakes(s: String): List<Mistake> {
    val a = JSONArray(s)
    return List(a.length()) { i ->
        val o = a.getJSONObject(i)
        Mistake(o.optString("t"), o.optString("o"), o.optString("w"), o.optString("f"), o.optString("e"), o.optInt("s"))
    }
}

/** Local-only SQLite storage. Nothing here ever leaves the phone (the app has no INTERNET permission). */
class Db private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "nexus.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE sessions(id INTEGER PRIMARY KEY AUTOINCREMENT, startMs INTEGER, durationSec INTEGER, metrics TEXT, mistakes TEXT)")
        db.execSQL("CREATE TABLE training(id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER, type TEXT, score REAL, detail TEXT)")
        db.execSQL("CREATE TABLE profiles(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, json TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    // ---- sessions -------------------------------------------------------------------------
    fun addSession(startMs: Long, durationSec: Int, m: AimMetrics, mistakes: List<Mistake>): Long {
        val cv = ContentValues().apply {
            put("startMs", startMs); put("durationSec", durationSec)
            put("metrics", metricsToJson(m).toString()); put("mistakes", mistakesToJson(mistakes).toString())
        }
        return writableDatabase.insert("sessions", null, cv)
    }

    private fun readSessions(where: String, args: Array<String>): List<SessionRecord> =
        readableDatabase.rawQuery(
            "SELECT id,startMs,durationSec,metrics,mistakes FROM sessions $where", args
        ).use { c ->
            val out = ArrayList<SessionRecord>()
            while (c.moveToNext()) {
                out.add(SessionRecord(c.getLong(0), c.getLong(1), c.getInt(2),
                    jsonToMetrics(JSONObject(c.getString(3))), jsonToMistakes(c.getString(4))))
            }
            out
        }

    fun sessions(limit: Int = 100): List<SessionRecord> = readSessions("ORDER BY id DESC LIMIT ?", arrayOf(limit.toString()))
    fun session(id: Long): SessionRecord? = readSessions("WHERE id = ?", arrayOf(id.toString())).firstOrNull()
    fun deleteSession(id: Long) { writableDatabase.delete("sessions", "id = ?", arrayOf(id.toString())) }

    // ---- training / touch tests ------------------------------------------------------------
    fun addTraining(type: String, score: Double, detail: JSONObject) {
        val cv = ContentValues().apply {
            put("ts", System.currentTimeMillis()); put("type", type); put("score", score); put("detail", detail.toString())
        }
        writableDatabase.insert("training", null, cv)
    }

    fun training(type: String, limit: Int = 10): List<TrainingRecord> =
        readableDatabase.rawQuery(
            "SELECT id,ts,type,score,detail FROM training WHERE type = ? ORDER BY id DESC LIMIT ?",
            arrayOf(type, limit.toString())
        ).use { c ->
            val out = ArrayList<TrainingRecord>()
            while (c.moveToNext()) out.add(TrainingRecord(c.getLong(0), c.getLong(1), c.getString(2), c.getDouble(3), JSONObject(c.getString(4))))
            out
        }

    fun latest(type: String): TrainingRecord? = training(type, 1).firstOrNull()

    // ---- sensitivity profiles --------------------------------------------------------------
    fun saveProfile(id: Long, name: String, json: JSONObject): Long {
        val cv = ContentValues().apply { put("name", name); put("json", json.toString()) }
        return if (id > 0 && writableDatabase.update("profiles", cv, "id = ?", arrayOf(id.toString())) > 0) id
        else writableDatabase.insert("profiles", null, cv)
    }

    fun profiles(): List<ProfileRow> =
        readableDatabase.rawQuery("SELECT id,name,json FROM profiles ORDER BY id", null).use { c ->
            val out = ArrayList<ProfileRow>()
            while (c.moveToNext()) out.add(ProfileRow(c.getLong(0), c.getString(1), JSONObject(c.getString(2))))
            out
        }

    fun deleteProfile(id: Long) { writableDatabase.delete("profiles", "id = ?", arrayOf(id.toString())) }

    companion object {
        @Volatile private var inst: Db? = null
        fun get(c: Context): Db = inst ?: synchronized(this) { inst ?: Db(c.applicationContext).also { inst = it } }
    }
}

/** User settings (voice, analysis frequency, overlay look, saved HUD layout). */
class Prefs(ctx: Context) {
    private val sp: SharedPreferences = ctx.getSharedPreferences("nexus", Context.MODE_PRIVATE)

    var voiceOn: Boolean
        get() = sp.getBoolean("voiceOn", true)
        set(v) { sp.edit().putBoolean("voiceOn", v).apply() }
    var voiceVolume: Float
        get() = sp.getFloat("voiceVol", 0.8f)
        set(v) { sp.edit().putFloat("voiceVol", v).apply() }
    /** 1 = rarely, 2 = normal, 3 = often */
    var voiceFreq: Int
        get() = sp.getInt("voiceFreq", 2)
        set(v) { sp.edit().putInt("voiceFreq", v).apply() }
    /** "en", "hi" (Hindi) or "ur" (Roman Urdu) */
    var lang: String
        get() = sp.getString("lang", "en") ?: "en"
        set(v) { sp.edit().putString("lang", v).apply() }
    var intervalMs: Int
        get() = sp.getInt("interval", 150)
        set(v) { sp.edit().putInt("interval", v).apply() }
    var batterySaver: Boolean
        get() = sp.getBoolean("saver", false)
        set(v) { sp.edit().putBoolean("saver", v).apply() }
    var overlayAlpha: Float
        get() = sp.getFloat("oAlpha", 0.9f)
        set(v) { sp.edit().putFloat("oAlpha", v).apply() }
    var panelScale: Float
        get() = sp.getFloat("oScale", 1.0f)
        set(v) { sp.edit().putFloat("oScale", v).apply() }
    var overlayX: Int
        get() = sp.getInt("oX", 24)
        set(v) { sp.edit().putInt("oX", v).apply() }
    var overlayY: Int
        get() = sp.getInt("oY", 220)
        set(v) { sp.edit().putInt("oY", v).apply() }
    var hudJson: String
        get() = sp.getString("hud", "") ?: ""
        set(v) { sp.edit().putString("hud", v).apply() }
    var activeProfile: Long
        get() = sp.getLong("profile", -1L)
        set(v) { sp.edit().putLong("profile", v).apply() }

    /** Battery-saver mode never samples faster than every 300 ms. */
    fun effectiveInterval(): Int = if (batterySaver) maxOf(intervalMs, 300) else intervalMs
}
