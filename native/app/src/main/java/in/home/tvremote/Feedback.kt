package `in`.home.tvremote

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator

enum class Buzz { Press, Step, Fail }

/** A firm click for a press, a light tick for each repeat or swipe step, and a double buzz when it failed. */
class Vibration(context: Context) {
    private val vibrator = context.getSystemService(Vibrator::class.java)

    fun play(buzz: Buzz) {
        if (vibrator?.hasVibrator() != true) return
        val presets = Build.VERSION.SDK_INT >= 29
        val effect = when (buzz) {
            Buzz.Fail -> VibrationEffect.createWaveform(longArrayOf(0, 70, 90, 70), -1)
            Buzz.Step -> if (presets) VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK) else VibrationEffect.createOneShot(15, 160)
            Buzz.Press -> if (presets) VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK) else VibrationEffect.createOneShot(40, 255)
        }
        // Not "touch" vibration: phones often have that switched off, and here it is how you know a press worked.
        if (Build.VERSION.SDK_INT >= 33) vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_MEDIA))
        else @Suppress("DEPRECATION") vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
    }
}
