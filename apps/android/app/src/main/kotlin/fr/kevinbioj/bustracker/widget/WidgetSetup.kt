package fr.kevinbioj.bustracker.widget

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.kevinbioj.bustracker.catalog.CatalogEndpoints
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.Network
import fr.kevinbioj.bustracker.settings.Settings
import fr.kevinbioj.bustracker.stops.NearbyDepartures
import fr.kevinbioj.bustracker.stops.StopResult
import fr.kevinbioj.bustracker.stops.StopSearch
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.Endpoint
import fr.kevinbioj.bustracker.support.LocationService
import fr.kevinbioj.bustracker.support.naturalOrder
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

data class LineChoice(val line: Line, val networkId: Int, val direction: LineDirection? = null)

fun mergeDirections(line: Int, found: List<LineDirection>, chosen: List<LineDirection>): List<LineDirection> {
	val known = found.map { it.id }.toSet()
	val missing = chosen.filter { it.line == line && it.id !in known }
	val isUndetermined = found.all { it.platforms.isEmpty() }
	return if (isUndetermined && missing.isNotEmpty()) missing else found + missing
}

class WidgetSetup(
	val kind: WidgetKind, known: WidgetConfiguration?, private val settings: Settings, val location: LocationService, val widgets: Widgets,
) {
	val isNew = known == null
	private var stopRef = known?.stop
	var stop by mutableStateOf<StopResult?>(null)
		private set
	var line by mutableStateOf(known?.line)
	var directions by mutableStateOf(known?.directions.orEmpty())
	var networks by mutableStateOf(emptyMap<Int, Network>())
		private set
	var position by mutableStateOf<Coordinate?>(null)
		private set

	val configuration: WidgetConfiguration?
		get() {
			val ref = stop?.ref ?: return null
			return when (kind) {
				WidgetKind.STOP -> WidgetConfiguration(ref, directions = directions)
				WidgetKind.LINE -> line?.let { WidgetConfiguration(ref, line = it) }
			}
		}

	suspend fun loadNetworks(): Unit? {
		if (networks.isEmpty()) API.fetch(CatalogEndpoints.networks)?.let { found -> networks = found.associateBy { it.id } }
		return Unit.takeIf { networks.isNotEmpty() }
	}

	suspend fun loadStop(): Unit? {
		val ref = stopRef
		if (stop == null && ref != null) stop = StopSearch.describe(setOf(ref))?.let { it.firstOrNull() ?: StopResult(ref, "", emptyList()) }
		return Unit.takeIf { stop != null || ref == null }
	}

	suspend fun locate() {
		position = location.coordinate()
	}

	fun choose(stop: StopResult) {
		if (stop.ref != this.stop?.ref) {
			directions = emptyList()
			line = stop.networks.flatMap { it.lines }.firstOrNull()?.line?.id
		}
		stopRef = stop.ref
		this.stop = stop
	}

	fun toggle(direction: LineDirection) {
		directions = if (isChosen(direction)) directions.filter { it.id != direction.id } else directions + direction
	}

	fun isChosen(direction: LineDirection): Boolean = directions.any { it.id == direction.id }

	fun distanceTo(stop: StopResult): Double? = position?.let { from -> stop.coordinate?.let(from::metersTo) }

	private fun List<StopResult>.nearestFirst(): List<StopResult> =
		filter { stop -> stop.networks.any { it.lines.isNotEmpty() } }
			.sortedWith(compareBy<StopResult, Double?>(nullsLast()) { distanceTo(it) }.thenBy(naturalOrder) { it.name })

	suspend fun favorites(): List<StopResult>? = StopSearch.describe(settings.favoriteStations)?.nearestFirst()

	suspend fun nearby(): List<StopResult> {
		val center = position ?: return emptyList()
		val endpoint = Endpoint.of<NearbyDepartures>("stops", "nearby", query = listOf("latitude" to center.latitude, "longitude" to center.longitude))
		val refs = API.fetch(endpoint)?.departures.orEmpty().mapNotNull { it.stopAreaRef }.toSet()
		return StopSearch.describe(refs).orEmpty().nearestFirst()
	}

	suspend fun search(query: String): List<StopResult> {
		val found = StopSearch.search(query, settings.countries, position)
		return if (position == null) found.filter { stop -> stop.networks.any { it.lines.isNotEmpty() } } else found.nearestFirst()
	}

	suspend fun choices(stop: StopResult): List<LineChoice> = coroutineScope {
		val lines = stop.networks.flatMap { network -> network.lines.map { LineChoice(it.line, network.id) } }
		if (kind == WidgetKind.LINE) return@coroutineScope lines
		lines.map { choice ->
			async {
				val departures = API.fetch(StopDepartures.endpoint(stop.ref, listOf(choice.line.id)))?.departures.orEmpty()
				mergeDirections(choice.line.id, LineDirection.of(choice.line.id, departures), directions)
					.map { choice.copy(direction = it) }
			}
		}.awaitAll().flatten()
	}
}
