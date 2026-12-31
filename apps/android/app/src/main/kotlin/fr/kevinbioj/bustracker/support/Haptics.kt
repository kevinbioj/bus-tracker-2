package fr.kevinbioj.bustracker.support

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.core.view.ViewCompat

fun View.tick() {
	performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
}

fun View.snap() {
	ViewCompat.performHapticFeedback(this, HapticFeedbackConstantsCompat.GESTURE_THRESHOLD_ACTIVATE)
}
