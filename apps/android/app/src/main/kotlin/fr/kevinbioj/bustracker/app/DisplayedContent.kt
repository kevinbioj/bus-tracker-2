package fr.kevinbioj.bustracker.app

import fr.kevinbioj.bustracker.data.Catalog
import fr.kevinbioj.bustracker.data.Line
import fr.kevinbioj.bustracker.data.LocationService
import fr.kevinbioj.bustracker.data.MapBackground
import fr.kevinbioj.bustracker.data.MapTheme
import fr.kevinbioj.bustracker.data.PathDisplay
import fr.kevinbioj.bustracker.data.Settings
import fr.kevinbioj.bustracker.data.StopMarker
import fr.kevinbioj.bustracker.data.StopPoint
import fr.kevinbioj.bustracker.data.VehicleMarker
import fr.kevinbioj.bustracker.map.DrawnJourney
import fr.kevinbioj.bustracker.map.DrawnLine
import fr.kevinbioj.bustracker.map.MapAppearance
import fr.kevinbioj.bustracker.map.MapContent
import fr.kevinbioj.bustracker.map.SelectedStop
import fr.kevinbioj.bustracker.map.colors

/** Traduit l'état de l'app en ce que la carte doit montrer. */
class DisplayedContent(
	private val settings: Settings,
	private val catalog: Catalog,
	private val location: LocationService,
	private val live: LiveData,
	private val navigator: Navigator,
	private val filter: () -> MapFilter?,
	private val isSystemDark: () -> Boolean,
) : MapContent {
	override val appearance: MapAppearance
		get() {
			val isDark = when (settings.mapTheme) {
				MapTheme.AUTO -> isSystemDark()
				MapTheme.LIGHT -> false
				MapTheme.DARK -> true
			}
			return when {
				settings.mapBackground == MapBackground.SATELLITE -> MapAppearance.SATELLITE
				isDark -> MapAppearance.DARK
				else -> MapAppearance.LIGHT
			}
		}
	override val showsUser: Boolean get() = location.isAuthorized
	override val coveredHeight: Double get() = navigator.coveredHeight.value.toDouble()

	override val vehicles: Map<String, VehicleMarker> get() = live.vehicles.items
	override val vehiclesRequest: Int get() = live.vehicles.seq
	override val selectedVehicleId: String? get() = navigator.activeJourneyId
	override val showsVehicleNumbers: Boolean get() = settings.showVehicleNumber

	override val stops: Collection<StopMarker> get() = if (settings.showStops) live.stops.items.values else emptyList()
	override val selectedStop: SelectedStop?
		get() = navigator.activeStopRef?.let { ref ->
			val board = live.describedBy(ref)
			SelectedStop(ref, board?.stop, board?.stopPointRef)
		}

	override fun lines(point: StopPoint): List<Line> =
		if (settings.showStopLines) point.lines.orEmpty().mapNotNull { catalog.line(it.id) } else emptyList()

	override val isLineFiltered: Boolean get() = filter()?.isByLine == true
	override val linePaths: List<DrawnLine>
		get() {
			val hidesLines = settings.pathDisplay != PathDisplay.JOURNEYS_AND_LINES || live.journeys[navigator.activeJourneyId]?.path != null
			if (hidesLines) return emptyList()
			return filter()?.lines(catalog).orEmpty().mapNotNull { line -> live.linePaths[line.id]?.let { DrawnLine(line.colors, it) } }
		}
	override val journey: DrawnJourney?
		get() {
			if (settings.pathDisplay == PathDisplay.DISABLED) return null
			val state = live.journeys[navigator.activeJourneyId]
			val details = state?.details ?: return null
			val line = catalog.line(details.lineId)
			// Attendre les couleurs évite un tracé noir, puis de la bonne couleur.
			if (line == null && details.lineId != null) return null
			return DrawnJourney(details, state.path, line.colors, settings.showJourneyStops)
		}
}
