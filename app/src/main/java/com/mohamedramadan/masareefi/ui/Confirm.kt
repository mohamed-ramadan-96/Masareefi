package com.mohamedramadan.masareefi.ui

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.Toast

/**
 * Save confirmation Mohamed asked for: a short, clear haptic tick plus the
 * native Android Toast at the bottom ("تم بنجاح" by default).
 *
 * Uses the Vibrator directly (VIBRATE permission) instead of Compose's
 * LocalHapticFeedback, which is easy to miss / can be disabled by the
 * system touch-feedback setting on some devices.
 */
fun Context.confirmSaved(message: String = "تم بنجاح") {
    vibrateShort()
    Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}

private fun Context.vibrateShort() {
    val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)
            ?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }
    if (vibrator?.hasVibrator() != true) return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        vibrator.vibrate(
            VibrationEffect.createOneShot(45, VibrationEffect.DEFAULT_AMPLITUDE)
        )
    } else {
        @Suppress("DEPRECATION")
        vibrator.vibrate(45)
    }
}
