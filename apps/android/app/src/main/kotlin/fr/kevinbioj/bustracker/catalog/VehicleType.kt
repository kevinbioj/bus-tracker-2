package fr.kevinbioj.bustracker.catalog

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.Symbols

enum class VehicleType(@StringRes private val labelId: Int, private val drawing: () -> ImageVector) {
	TRAMWAY(R.string.vehicle_type_tramway, { Symbols.tram }),
	SUBWAY(R.string.vehicle_type_subway, { Symbols.subway }),
	RAIL(R.string.vehicle_type_train, { Symbols.train }),
	TROLLEY(R.string.vehicle_type_trolleybus, { Symbols.doubleDecker }),
	FUNICULAR(R.string.vehicle_type_funicular, { Symbols.funicular }),
	GONDOLA(R.string.vehicle_type_gondola, { Symbols.gondola }),
	BUS(R.string.vehicle_type_bus, { Symbols.bus }),
	FERRY(R.string.vehicle_type_ferry, { Symbols.boat }),
	COACH(R.string.vehicle_type_coach, { Symbols.bus }),
	UNKNOWN(R.string.vehicle_type_other, { Symbols.bus }),
	;

	val label: String get() = string(labelId)
	val symbol: ImageVector get() = drawing()
}
