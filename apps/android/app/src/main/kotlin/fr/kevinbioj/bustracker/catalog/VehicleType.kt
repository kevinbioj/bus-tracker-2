package fr.kevinbioj.bustracker.catalog

import androidx.compose.ui.graphics.vector.ImageVector
import fr.kevinbioj.bustracker.ui.Symbols

enum class VehicleType(val label: String, private val drawing: () -> ImageVector) {
	TRAMWAY("Tramway", { Symbols.tram }),
	SUBWAY("Métro", { Symbols.subway }),
	RAIL("Train", { Symbols.train }),
	TROLLEY("Trolleybus", { Symbols.doubleDecker }),
	FUNICULAR("Funiculaire", { Symbols.funicular }),
	GONDOLA("Télécabine", { Symbols.gondola }),
	BUS("Bus", { Symbols.bus }),
	FERRY("Ferry", { Symbols.boat }),
	COACH("Car", { Symbols.bus }),
	UNKNOWN("Autre", { Symbols.bus }),
	;

	val symbol: ImageVector get() = drawing()
}
