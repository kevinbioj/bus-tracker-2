package fr.kevinbioj.bustracker.support

import android.view.HapticFeedbackConstants
import android.view.View

/** Retour tactile d'un choix. */
fun View.tick() {
	performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
}
