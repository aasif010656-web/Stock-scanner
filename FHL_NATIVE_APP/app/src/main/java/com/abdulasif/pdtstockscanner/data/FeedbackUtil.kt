package com.abdulasif.pdtstockscanner.data

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

object FeedbackUtil {
    fun playBeep(isError: Boolean = false) {
        runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_MUSIC, if (isError) 80 else 65)
            tg.startTone(
                if (isError) ToneGenerator.TONE_PROP_NACK else ToneGenerator.TONE_PROP_BEEP,
                if (isError) 180 else 95
            )
            Thread {
                Thread.sleep(260)
                runCatching { tg.release() }
            }.start()
        }
    }

    @Suppress("DEPRECATION")
    fun vibrate(context: Context, isError: Boolean = false) {
        runCatching {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator == null || !vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = if (isError) {
                    VibrationEffect.createWaveform(longArrayOf(0, 80, 60, 120), -1)
                } else {
                    VibrationEffect.createOneShot(45, VibrationEffect.DEFAULT_AMPLITUDE)
                }
                vibrator.vibrate(effect)
            } else {
                vibrator.vibrate(if (isError) 160L else 45L)
            }
        }
    }
}
