package fr.kevinbioj.bustracker.app

import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.VehicleType
import fr.kevinbioj.bustracker.journeys.JourneyPath
import fr.kevinbioj.bustracker.journeys.VehicleMarker
import fr.kevinbioj.bustracker.map.DrawnJourney
import fr.kevinbioj.bustracker.map.DrawnLine
import fr.kevinbioj.bustracker.map.MapAppearance
import fr.kevinbioj.bustracker.map.MapContent
import fr.kevinbioj.bustracker.map.SelectedStop
import fr.kevinbioj.bustracker.settings.MapBackground
import fr.kevinbioj.bustracker.settings.MapTheme
import fr.kevinbioj.bustracker.settings.PathDisplay
import fr.kevinbioj.bustracker.stops.StopMarker
import fr.kevinbioj.bustracker.stops.StopPoint
import fr.kevinbioj.bustracker.stops.stopIdOf
import fr.kevinbioj.bustracker.support.LineColors

class DisplayedContent(private val model: AppModel) : MapContent {
	private val settings get() = model.settings
	private val live get() = model.live
	private val navigator get() = model.navigator

	override val appearance: MapAppearance
		get() {
			val isDark = when (settings.mapTheme) {
				MapTheme.AUTO -> model.isSystemDark
				MapTheme.LIGHT -> false
				MapTheme.DARK -> true
			}
			return when {
				settings.mapBackground == MapBackground.SATELLITE -> MapAppearance.SATELLITE
				isDark -> MapAppearance.DARK
				else -> MapAppearance.LIGHT
			}
		}
	override val showsUser: Boolean get() = model.location.isAuthorized
	override val coveredHeight: Double get() = navigator.coveredHeight.value.toDouble()

	override val isReservedToJourney: Boolean get() = navigator.isFollowing
	override val vehicles: Map<String, VehicleMarker>
		get() = if (isReservedToJourney) live.vehicles.items.filterKeys { it == selectedVehicleId } else live.vehicles.items
	override val vehiclesRequest: Int get() = live.vehicles.seq
	override val selectedVehicleId: String? get() = navigator.activeJourneyId
	override val selectedPath: JourneyPath? get() = live.journeys[navigator.activeJourneyId]?.path
	override val showsVehicleNumbers: Boolean get() = settings.showVehicleNumber

	override val stops: Collection<StopMarker> get() = if (model.showsStops) live.stops.items.values else emptyList()
	override val selectedStop: SelectedStop? get() = navigator.activeStopRef?.let { SelectedStop(it, live.describedBy(it)) }

	override fun lines(point: StopPoint): List<Line> =
		if (settings.showStopLines) point.lines.mapNotNull { model.catalog.line(it.id) } else emptyList()

	override val isLineFiltered: Boolean get() = model.filter?.isByLine == true
	override val linePaths: List<DrawnLine>
		get() {
			val hidesLines = settings.pathDisplay != PathDisplay.JOURNEYS_AND_LINES || isReservedToJourney ||
				live.journeys[navigator.activeJourneyId]?.path != null
			if (hidesLines) return emptyList()
			return model.filteredLines.mapNotNull { line ->
				live.linePaths[line.id]?.takeIf { it.isNotEmpty() }?.let { DrawnLine(line.id, line.type == VehicleType.RAIL, line.colors, it) }
			}
		}
	override val tracedLineIds: Set<Int> get() = if (settings.showStops) linePaths.mapTo(HashSet()) { it.id } else emptySet()
	override val servedStopIds: Set<String>
		get() = journey?.takeIf { it.showsCalls }?.journey?.calls.orEmpty().filter { it.coordinate != null }.mapTo(HashSet()) { stopIdOf(it.stopRef) }
	override val journey: DrawnJourney?
		get() {
			if (settings.pathDisplay == PathDisplay.DISABLED) return null
			val state = live.journeys[navigator.activeJourneyId]
			val details = state?.details?.value ?: return null
			val line = model.catalog.line(details.lineId)
			// Attendre les couleurs évite un tracé noir, puis de la bonne couleur.
			if (line == null && details.lineId != null) return null
			return DrawnJourney(details, state.path, line?.colors ?: LineColors(), line?.type == VehicleType.RAIL, settings.showJourneyStops)
		}
}
