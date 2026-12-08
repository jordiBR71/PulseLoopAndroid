package com.pulseloop.service

import android.content.Context
import android.speech.tts.TextToSpeech
import com.pulseloop.data.entity.ActivitySessionEntity
import java.util.Locale

/**
 * Spoken updates during a live workout, in Spanish: every [INTERVAL_SECONDS] of active time it says
 * the elapsed minutes, heart rate and zone, and it announces each completed kilometre. Off when
 * the user turns it off in Wearable settings ([isEnabled]).
 */
class WorkoutVoiceCoach(private val context: Context) {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var lastAnnouncedSecond = 0
    private var lastKm = 0

    fun start() {
        lastAnnouncedSecond = 0
        lastKm = 0
        if (!isEnabled(context)) return
        if (tts != null) return
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = tts?.setLanguage(Locale("es", "ES"))
                ready = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
                if (ready) say("Entrenamiento iniciado")
            }
        }
    }

    fun onTick(elapsedSeconds: Int, distanceMeters: Double, heartRate: Int?, zone: HeartRateZones.Zone) {
        if (!ready) return
        val km = (distanceMeters / 1000.0).toInt()
        if (km > lastKm) {
            lastKm = km
            say("Kilómetro $km" + heartRatePhrase(heartRate, zone))
            lastAnnouncedSecond = elapsedSeconds
            return
        }
        if (elapsedSeconds >= lastAnnouncedSecond + INTERVAL_SECONDS && elapsedSeconds > 0) {
            lastAnnouncedSecond = elapsedSeconds - elapsedSeconds % INTERVAL_SECONDS
            say("${elapsedSeconds / 60} minutos" + heartRatePhrase(heartRate, zone))
        }
    }

    fun finish(session: ActivitySessionEntity) {
        if (ready) {
            val end = session.endedAt ?: System.currentTimeMillis()
            val minutes = (((end - session.startedAt) / 1000.0 - session.totalPauseSeconds) / 60).toInt()
            val avg = session.avgHeartRate?.toInt()
            say("Entrenamiento terminado. $minutes minutos" + (avg?.let { ", pulso medio $it" } ?: ""))
        }
        // Let the last phrase finish before releasing the engine.
        val engine = tts
        tts = null
        ready = false
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ engine?.shutdown() }, 8_000L)
    }

    fun stop() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        ready = false
    }

    private fun heartRatePhrase(heartRate: Int?, zone: HeartRateZones.Zone): String =
        if (heartRate == null || heartRate <= 0) "" else ". Pulso $heartRate, zona ${HeartRateZones.spanishLabel(zone)}"

    private fun say(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_ADD, null, "pulseloop-${System.nanoTime()}")
    }

    companion object {
        const val INTERVAL_SECONDS = 5 * 60
        private const val PREFS = "workout_voice"
        private const val KEY_ENABLED = "enabled"

        fun isEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

        fun setEnabled(context: Context, enabled: Boolean) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, enabled).apply()
        }
    }
}
