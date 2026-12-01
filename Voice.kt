package com.nexus.coach.service

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import com.nexus.coach.analysis.AdviceKey
import com.nexus.coach.data.Prefs
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.Locale

/** What the Live screen and the dashboard observe while a session runs. */
data class LiveUi(
    val running: Boolean = false,
    val paused: Boolean = false,
    val warmup: Boolean = false,
    val advice: String = "",
    val samples: Int = 0,
    val elapsedSec: Int = 0,
    val score: Int = -1,
    val lastSessionId: Long = -1
)

object CoachState {
    val ui = MutableStateFlow(LiveUi())
}

/**
 * Optional spoken coaching through Android's built-in Text-to-Speech.
 * Cooldowns keep it from talking too much: the same tip is never repeated inside twice the gap.
 * Roman Urdu has no dedicated Android voice, so it is spoken by the English (India) voice.
 */
class VoiceCoach(ctx: Context, private val prefs: Prefs) : TextToSpeech.OnInitListener {
    private val tts = TextToSpeech(ctx.applicationContext, this)
    private var ready = false
    private var lastSpoken = 0L
    private var lastKey: AdviceKey? = null
    @Volatile var muted = false

    override fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        if (ready) {
            tts.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            )
            tts.setLanguage(
                when (prefs.lang) {
                    "hi" -> Locale("hi", "IN")
                    "ur" -> Locale("en", "IN")
                    else -> Locale.ENGLISH
                }
            )
        }
    }

    fun maybeSpeak(key: AdviceKey, text: String) {
        if (!ready || muted || !prefs.voiceOn) return
        val now = SystemClock.elapsedRealtime()
        val base = when (prefs.voiceFreq) { 1 -> 45_000L; 3 -> 12_000L; else -> 25_000L }
        val gap = if (key == AdviceKey.GOOD) base * 2 else base
        if (now - lastSpoken < gap) return
        if (key == lastKey && now - lastSpoken < gap * 2) return
        lastSpoken = now
        lastKey = key
        val p = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, prefs.voiceVolume) }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, p, "nexus")
    }

    fun shutdown() {
        tts.stop()
        tts.shutdown()
    }
}
