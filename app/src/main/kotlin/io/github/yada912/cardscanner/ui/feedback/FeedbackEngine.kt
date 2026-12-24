package io.github.yada912.cardscanner.ui.feedback

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

enum class FeedbackCue {
    ARMED,
    TAG_DETECTED,
    SUCCESS,
    RECOGNIZED,
    LOW_BALANCE,
    ERROR,
}

/**
 * Lightweight haptic + optional short audio feedback engine using native Android APIs.
 * Gracefully degrades if hardware vibrator or audio stream is unavailable.
 */
class FeedbackEngine(context: Context) {
    private val appContext = context.applicationContext

    private val vibrator: Vibrator? by lazy {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        }.getOrNull()
    }

    fun play(
        cue: FeedbackCue,
        hapticsEnabled: Boolean,
        soundEnabled: Boolean,
    ) {
        if (hapticsEnabled) {
            runCatching { vibrate(cue) }
        }
        if (soundEnabled) {
            runCatching { beep(cue) }
        }
    }

    private fun vibrate(cue: FeedbackCue) {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        val effect = when (cue) {
            FeedbackCue.ARMED -> VibrationEffect.createOneShot(25L, 120)
            FeedbackCue.TAG_DETECTED -> VibrationEffect.createOneShot(35L, 180)
            FeedbackCue.SUCCESS -> VibrationEffect.createWaveform(longArrayOf(0L, 30L, 40L, 55L), intArrayOf(0, 180, 0, 220), -1)
            FeedbackCue.RECOGNIZED -> VibrationEffect.createWaveform(longArrayOf(0L, 25L, 35L, 25L, 35L, 50L), -1)
            FeedbackCue.LOW_BALANCE -> VibrationEffect.createWaveform(longArrayOf(0L, 90L, 60L, 90L), -1)
            FeedbackCue.ERROR -> VibrationEffect.createOneShot(180L, 255)
        }
        vib.vibrate(effect)
    }

    private fun beep(cue: FeedbackCue) {
        val toneType = when (cue) {
            FeedbackCue.ARMED -> ToneGenerator.TONE_PROP_BEEP
            FeedbackCue.TAG_DETECTED -> ToneGenerator.TONE_PROP_ACK
            FeedbackCue.SUCCESS -> ToneGenerator.TONE_PROP_BEEP2
            FeedbackCue.RECOGNIZED -> ToneGenerator.TONE_SUP_CONFIRM
            FeedbackCue.LOW_BALANCE -> ToneGenerator.TONE_SUP_ERROR
            FeedbackCue.ERROR -> ToneGenerator.TONE_PROP_NACK
        }
        val gen = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 45)
        try {
            gen.startTone(toneType, 90)
        } finally {
            gen.release()
        }
    }
}
