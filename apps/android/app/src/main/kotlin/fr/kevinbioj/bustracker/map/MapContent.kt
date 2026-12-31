package fr.kevinbioj.bustracker.map

import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.journeys.Call
import fr.kevinbioj.bustracker.journeys.Journey
import fr.kevinbioj.bustracker.journeys.JourneyPath
import fr.kevinbioj.bustracker.journeys.VehicleMarker
import fr.kevinbioj.bustracker.stops.StopBoard
import fr.kevinbioj.bustracker.stops.StopMarker
import fr.kevinbioj.bustracker.stops.StopPoint
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.LineColors

/**
 * Ce que la carte doit montrer. Chaque propriété se lit dans un état observable : la couche qui s'en sert se
 * redessine quand elle change, sans qu'on ait à le lui demander.
 */
interface MapContent : StopsContent {
	val appearance: MapAppearance
	val showsUser: Boolean

	/** Hauteur, en dp, que ce qui est posé sur la carte lui cache en bas. */
	val coveredHeight: Double

	/** En suivi, la carte ne montre que la course, et n'accepte plus que le zoom, autour d'elle. */
	val isReservedToJourney: Boolean

	val vehicles: Map<String, VehicleMarker>

	/** Change quand [vehicles] répond à une nouvelle demande : autre emprise ou autre filtre. */
	val vehiclesRequest: Int
	val selectedVehicleId: String?

	val selectedPath: JourneyPath?
	val showsVehicleNumbers: Boolean

	val linePaths: List<DrawnLine>
	val journey: DrawnJourney?
}

interface StopsContent {
	val stops: Collection<StopMarker>
	val selectedStop: SelectedStop?

	fun lines(point: StopPoint): List<Line>

	/** Des lignes choisies méritent leurs libellés à tout zoom. */
	val isLineFiltered: Boolean

	/** Lignes dont le tracé porte les stations : leurs plaques feraient double emploi. */
	val tracedLineIds: Set<Int>

	/** Quais déjà montrés sur le tracé de la course ; voir `stopIdOf`. */
	val servedStopIds: Set<String>
}

enum class MapAppearance(val isDark: Boolean) { LIGHT(false), DARK(true), SATELLITE(true) }

data class SelectedStop(val ref: String, val board: StopBoard?) {
	val stationRef: String get() = board?.stop?.ref ?: ref
}

data class DrawnLine(val id: Int, val isRail: Boolean, val colors: LineColors, val segments: List<List<Coordinate>>)

data class DrawnJourney(
	val journey: Journey, val path: JourneyPath?, val colors: LineColors, val isRail: Boolean, private val showsCalls: Boolean,
) {
	val drawnCalls: List<Call> get() = if (showsCalls) journey.calls.filter { it.coordinate != null } else emptyList()
}
