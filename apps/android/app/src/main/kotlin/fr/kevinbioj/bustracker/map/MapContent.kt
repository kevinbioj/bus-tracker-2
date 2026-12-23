package fr.kevinbioj.bustracker.map

import fr.kevinbioj.bustracker.data.Journey
import fr.kevinbioj.bustracker.data.JourneyPath
import fr.kevinbioj.bustracker.data.Line
import fr.kevinbioj.bustracker.data.StopBoard
import fr.kevinbioj.bustracker.data.StopMarker
import fr.kevinbioj.bustracker.data.StopPoint
import fr.kevinbioj.bustracker.data.VehicleMarker
import fr.kevinbioj.bustracker.support.Coordinate

/**
 * Ce que la carte doit montrer. Chaque propriété se lit dans un état observable : la couche qui s'en sert se
 * redessine quand elle change, sans qu'on ait à le lui demander.
 */
interface MapContent {
	val appearance: MapAppearance
	val showsUser: Boolean

	/** Hauteur, en dp, que ce qui est posé sur la carte lui cache en bas. */
	val coveredHeight: Double

	val vehicles: Map<String, VehicleMarker>

	/** Change quand [vehicles] répond à une nouvelle demande : autre emprise ou autre filtre. */
	val vehiclesRequest: Int
	val selectedVehicleId: String?
	val showsVehicleNumbers: Boolean

	val stops: Collection<StopMarker>
	val selectedStop: SelectedStop?

	/** Lignes à rappeler sous un quai. */
	fun lines(point: StopPoint): List<Line>

	/** Des lignes choisies méritent leurs libellés et leurs quais à tout zoom. */
	val isLineFiltered: Boolean
	val linePaths: List<DrawnLine>
	val journey: DrawnJourney?
}

/** [isDark] : les textes posés sur le fond doivent être clairs. */
enum class MapAppearance(val isDark: Boolean) { LIGHT(false), DARK(true), SATELLITE(true) }

/** [stop] est nul tant que l'arrêt choisi n'est pas chargé, et [pointRef] pour une station entière. */
data class SelectedStop(val ref: String, val stop: StopBoard.Stop?, val pointRef: String?)

/** Couleurs hexadécimales d'une ligne, avec ou sans croisillon. */
data class LineColors(val fill: String, val stroke: String)

val Line?.colors: LineColors
	get() = LineColors(this?.color ?: Line.DEFAULT_COLOR, this?.textColor ?: Line.DEFAULT_TEXT_COLOR)

data class DrawnLine(val colors: LineColors, val segments: List<List<Coordinate>>)

data class DrawnJourney(val journey: Journey, val path: JourneyPath?, val colors: LineColors, val showsCalls: Boolean)
