package com.example.overbolt.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import kotlin.math.max

/**
 * =========================================================================================
 * OVERBOLT OS — AUDIO-DUCKING VOICE COACH & CUSTOM DCFC MP3 ALERT ENGINE
 * =========================================================================================
 *
 * Covers THREE signature audio features requested for your 2021 Bolt EV:
 *   1. Feature #1 (Prius End-of-Trip Readout): Speaks your mi/kWh, MPGe, actual paid cents,
 *      Prius savings, and IRS tax deduction over the Bolt speakers as soon as you park.
 *   2. Feature #6 (DCFC Step-Down Custom MP3/Music Player): Plays your chosen local MP3/WAV
 *      file when your Bolt hits the 55% or 68% DCFC charging cliff so you know by ear.
 *   3. Feature #8 ("LOW" Battery Audio-Ducking Survival Coach): Temporarily pauses/ducks
 *      Spotify or YouTube using `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`, announces your exact
 *      remaining kWh and real miles left, and tells you how many miles you immediately gain
 *      by turning off the 7.5 kW cabin heater or dropping highway speed to 55 mph!
 */
class BoltAudioAndVoiceCoach(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var tts: TextToSpeech? = null
    private var isTtsReady = false
    private var mediaPlayer: MediaPlayer? = null
    private var activeFocusRequest: AudioFocusRequest? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.US
                tts?.setSpeechRate(1.02f)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) { abandonDuckingFocus() }
                    @Deprecated("Deprecated in API 21")
                    override fun onError(utteranceId: String?) { abandonDuckingFocus() }
                })
                isTtsReady = true
            }
        }
    }

    /**
     * Temporarily lowers ("ducks") or pauses music/podcasts on Android Auto while OverBolt
     * speaks an important announcement over the Bolt's cabin speakers.
     */
    private fun requestDuckingFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attrs)
                .build()
            activeFocusRequest = req
            audioManager.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                null,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            )
        }
    }

    private fun abandonDuckingFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            activeFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(null)
        }
    }

    /** Speaks any message with transient audio ducking (used for Prius summary & Low Battery coach). */
    fun speakWithAudioDucking(message: String) {
        if (!isTtsReady) return
        requestDuckingFocus()
        tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "overbolt_${System.currentTimeMillis()}")
    }

    /**
     * Feature #8: Builds and speaks the "LOW" Battery Survival Coach script with exact kWh
     * and climate/speed trade-off math.
     */
    fun buildAndSpeakLowBatteryCoach(
        rawSocPercent: Double,
        remainingKwh: Double,
        currentSpeedMph: Double,
        cabinHvacKw: Double,
        recentEfficiencyMiPerKwh: Double
    ): String {
        val currentMilesLeft = remainingKwh * recentEfficiencyMiPerKwh.coerceIn(2.0, 5.5)

        // Turning off a 3.5 kW cabin heater at 55 mph recovers roughly ~0.5 to 0.8 mi/kWh!
        val hvacGainMiPerKwh = (cabinHvacKw * 0.22).coerceIn(0.0, 1.2)
        val milesGainedNoHvac = max(0.0, remainingKwh * hvacGainMiPerKwh)

        // Aerodynamic drag grows with the square of speed: dropping from >60 mph to 55 mph adds ~18-25% range
        val speedDropGainMiles = if (currentSpeedMph > 58.0) {
            currentMilesLeft * ((currentSpeedMph - 55.0) * 0.015).coerceIn(0.08, 0.30)
        } else 0.0

        val hvacClause = if (cabinHvacKw > 0.4) {
            String.format(
                Locale.US,
                " Turning off climate control right now will immediately add %.1f miles.",
                milesGainedNoHvac
            )
        } else {
            " Climate control is already minimal."
        }

        val speedClause = if (speedDropGainMiles > 0.5) {
            String.format(
                Locale.US,
                " Slowing from %d to 55 miles per hour will add another %.1f miles.",
                currentSpeedMph.toInt(),
                speedDropGainMiles
            )
        } else ""

        val script = String.format(
            Locale.US,
            "Low battery alert. State of charge is %.1f percent with %.1f kilowatt hours remaining. " +
                "At your current pace, you have about %.1f real miles left.%s%s",
            rawSocPercent,
            remainingKwh,
            currentMilesLeft,
            hvacClause,
            speedClause
        )
        speakWithAudioDucking(script)
        return script
    }

    /**
     * Feature #6: Plays the user's selected local MP3/WAV audio file (via SAF URI) for the
     * 55% or 68% Bolt DCFC Step-Down Cliff. Falls back to spoken TTS if no audio file is assigned.
     */
    fun triggerDcfcStepDownAlert(stage: Int, customAudioUriString: String) {
        if (customAudioUriString.isNotBlank()) {
            runCatching {
                mediaPlayer?.release()
                requestDuckingFocus()
                mediaPlayer = MediaPlayer().apply {
                    setDataSource(context, Uri.parse(customAudioUriString))
                    setOnCompletionListener {
                        abandonDuckingFocus()
                        it.release()
                    }
                    prepare()
                    start()
                }
                return
            }
        }
        val fallbackSpeech = if (stage >= 2) {
            "Fast charge alert: Bolt has reached the 68 percent charging cliff. Power is dropping below 24 kilowatts. Unplug now for fastest travel."
        } else {
            "Fast charge update: Bolt has passed 55 percent and stepped down to 37 kilowatts."
        }
        speakWithAudioDucking(fallbackSpeech)
    }

    fun release() {
        runCatching {
            mediaPlayer?.release()
            tts?.stop()
            tts?.shutdown()
            abandonDuckingFocus()
        }
    }
}
