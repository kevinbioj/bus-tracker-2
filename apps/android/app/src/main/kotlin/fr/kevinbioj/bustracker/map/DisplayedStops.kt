package fr.kevinbioj.bustracker.map

import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.VehicleType
import fr.kevinbioj.bustracker.stops.StopMarker
import fr.kevinbioj.bustracker.stops.StopPoint
import fr.kevinbioj.bustracker.stops.stopIdOf
import fr.kevinbioj.bustracker.support.Coordinate

private const val STOPS_MIN_ZOOM = 14.0

/** Un cran plus tôt que sur le web : un écran de téléphone montre moins de terrain au même zoom. */
private const val POINTS_MIN_ZOOM = 15.5

/** Jusqu'où les arrêts se détaillent à ce zoom. Filtrée par ligne, la carte a la place de montrer les quais plus tôt. */
enum class StopDetail {
	NONE, STATIONS, POINTS;

	companion object {
		fun shown(zoom: Double, isLineFiltered: Boolean) = at(zoom, POINTS_MIN_ZOOM, isLineFiltered)

		/**
		 * Les quais se chargent un peu avant le zoom qui les montre. Avant cela, ils disent quelles stations dessert la
		 * course affichée, et où placer celles des lignes tracées.
		 */
		fun loaded(zoom: Double, isLineFiltered: Boolean, tracesLines: Boolean = false, tracesJourney: Boolean = false) =
			if (tracesLines && zoom >= LINE_STOPS_MIN_ZOOM) POINTS else at(zoom, POINTS_MIN_ZOOM - 0.5, isLineFiltered || tracesJourney)

		private fun at(zoom: Double, pointsZoom: Double, isLineFiltered: Boolean) = when {
			zoom < STOPS_MIN_ZOOM -> NONE
			isLineFiltered || zoom >= pointsZoom -> POINTS
			else -> STATIONS
		}
	}
}

internal data class DisplayedStop(
	val ref: String,
	val coordinate: Coordinate,
	val name: String,
	val mode: VehicleType,
	val lines: List<Line>,
	val isSelected: Boolean,
)

/** Ceux que la carte dessine, et qu'on peut donc toucher. */
internal fun displayedStops(content: StopsContent, camera: MapCamera): List<DisplayedStop> = displayedStops(content, camera.viewport?.zoom)

internal fun displayedStops(content: StopsContent, settledZoom: Double?): List<DisplayedStop> {
	val zoom = settledZoom ?: return emptyList()
	val selectedRef = content.selectedStop?.ref
	val board = content.selectedStop?.board
	val selectedArea = board?.stop?.ref ?: selectedRef
	val selectedPoint = board?.stopPoint?.ref

	fun station(stop: StopMarker) =
		DisplayedStop(stop.ref, stop.coordinate, stop.name, stop.mode, emptyList(), isSelected = stop.ref == selectedArea)

	fun point(point: StopPoint, stop: StopMarker): DisplayedStop {
		val name = point.name ?: stop.name
		return DisplayedStop(
			ref = point.ref,
			coordinate = point.coordinate,
			name = point.platformCode?.let { "$name ($it)" } ?: name,
			mode = point.mode ?: stop.mode,
			lines = if (zoom >= POINTS_MIN_ZOOM) content.lines(point) else emptyList(),
			isSelected = point.ref == selectedPoint || point.ref == selectedRef || selectedPoint == null && stop.ref == selectedArea,
		)
	}

	val servedStopIds = content.servedStopIds
	val tracedLineIds = content.tracedLineIds
	fun isTraced(stop: StopMarker) = stop.stopPoints.any { point -> point.lines.any { it.id in tracedLineIds } }

	val detail = StopDetail.shown(zoom, content.isLineFiltered)
	val stops = if (detail == StopDetail.NONE) emptyList() else content.stops.flatMap { stop ->
		// Un point sur le tracé montre déjà la station d'une ligne, ou le quai d'une course.
		val platforms = stop.stopPoints.filter { stopIdOf(it.ref) !in servedStopIds }
		when {
			isTraced(stop) -> emptyList()
			stop.stopPoints.isEmpty() -> listOf(station(stop))
			detail == StopDetail.STATIONS -> if (platforms.size == stop.stopPoints.size) listOf(station(stop)) else emptyList()
			else -> platforms.map { point(it, stop) }
		}
	}
	val isOnPath = selectedRef != null && stopIdOf(selectedRef) in servedStopIds ||
		zoom >= LINE_STOPS_MIN_ZOOM && content.stops.any { it.ref == selectedArea && isTraced(it) }
	if (board == null || isOnPath || stops.any { it.isSelected }) return stops
	// L'arrêt consulté reste repérable à tout zoom.
	return stops + DisplayedStop(
		ref = selectedPoint ?: board.stop.ref,
		coordinate = board.coordinate,
		name = board.name,
		mode = board.stop.mode,
		lines = emptyList(),
		isSelected = true,
	)
}
