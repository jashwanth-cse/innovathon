package org.accesspath.prototype

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator

enum class GuidanceCue { LEFT, RIGHT, STOP, ARRIVAL }

object GuidanceHaptics {
    fun pattern(cue: GuidanceCue): LongArray = when (cue) {
        GuidanceCue.LEFT -> longArrayOf(0, 120, 100, 120)
        GuidanceCue.RIGHT -> longArrayOf(0, 420)
        GuidanceCue.STOP -> longArrayOf(0, 100, 70, 100, 70, 100)
        GuidanceCue.ARRIVAL -> longArrayOf(0, 360, 150, 360)
    }

    fun play(context: Context, cue: GuidanceCue) {
        if (!context.getSharedPreferences("accesspath_preferences", Context.MODE_PRIVATE).getBoolean("vibration", true)) return
        val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (vibrator.hasVibrator()) vibrator.vibrate(VibrationEffect.createWaveform(pattern(cue), -1))
    }
}
