package fr.kevinbioj.bustracker.journeys

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.scheme

enum class CallStatus {
	SCHEDULED, UNSCHEDULED, SKIPPED;

	@Composable
	fun color(isRealtime: Boolean): Color = when (this) {
		SKIPPED -> palette.cancelled
		UNSCHEDULED -> palette.extraCall
		SCHEDULED -> if (isRealtime) palette.onTime else scheme.onSurface
	}
}

enum class OnDemand(val label: String, private val drawing: () -> ImageVector) {
	PHONE("Montée sur réservation", { Symbols.phone }),
	DRIVER("Montée sur signe au conducteur", { Symbols.hand }),
	;

	val symbol: ImageVector get() = drawing()
}
