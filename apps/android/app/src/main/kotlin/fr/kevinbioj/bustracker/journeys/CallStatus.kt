package fr.kevinbioj.bustracker.journeys

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.support.string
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

enum class OnDemand(@StringRes private val labelId: Int, private val drawing: () -> ImageVector) {
	PHONE(R.string.boarding_by_reservation_only, { Symbols.phone }),
	DRIVER(R.string.signal_the_driver_to_board, { Symbols.hand }),
	;

	val label: String get() = string(labelId)
	val symbol: ImageVector get() = drawing()
}
