package fr.kevinbioj.bustracker.realtime

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.kevinbioj.bustracker.alerts.ServiceAlert
import fr.kevinbioj.bustracker.journeys.Call
import fr.kevinbioj.bustracker.journeys.Journey
import fr.kevinbioj.bustracker.journeys.JourneyPath
import fr.kevinbioj.bustracker.journeys.VehicleMarker
import fr.kevinbioj.bustracker.stops.BoardDirection
import fr.kevinbioj.bustracker.stops.BoardKey
import fr.kevinbioj.bustracker.stops.Departure
import fr.kevinbioj.bustracker.stops.StopBoard
import fr.kevinbioj.bustracker.stops.StopMarker
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.Remote
import fr.kevinbioj.bustracker.support.updated

/**
 * Copie d'une collection que le serveur envoie par différences. Il repart de zéro à chaque connexion et quand
 * l'abonnement cesse : l'ancienne copie ne sert alors plus de base à ce qui suit.
 */
class Mirror<T>(private val key: (T) -> String) {
	var items by mutableStateOf(emptyMap<String, T>())
		private set

	/** Demande à laquelle répond la copie. */
	var seq by mutableStateOf(0)
		private set
	private var isOutdated = false
	private var ignoredUntil = 0

	/** Garde l'ancienne copie à l'écran jusqu'à la première réponse. */
	fun restart() {
		isOutdated = true
	}

	/** Oublie tout, y compris les réponses encore en route aux demandes faites jusqu'à [seq]. */
	fun clear(seq: Int) {
		items = emptyMap()
		ignoredUntil = seq
	}

	fun apply(changes: ServerMessage.Changes<T>) {
		if (changes.seq <= ignoredUntil) return
		val base = if (isOutdated) emptyMap() else items
		isOutdated = false
		seq = changes.seq
		items = HashMap(base).apply {
			changes.remove.forEach(::remove)
			changes.upsert.forEach { put(key(it), it) }
		}
	}
}

data class JourneyState(
	val details: Remote<Journey> = Remote.Loading,
	val path: JourneyPath? = null,
	val alerts: List<ServiceAlert> = emptyList(),
) {
	/**
	 * Vrai si, pour desservir cet arrêt, il a fallu quitter le terminus. Le rang de l'arrêt n'y suffit pas : il
	 * commence à 0 ou à 1 selon les sources.
	 */
	fun isPastOrigin(call: Call): Boolean {
		val coordinate = call.coordinate
		return when {
			call.stopOrder <= 0 -> false
			path == null || coordinate == null -> call.stopOrder > 1
			else -> path.metersFromOrigin(coordinate, call.distanceTraveled) > 60
		}
	}
}

/** Départs autour de [center], position de l'utilisateur ou centre de la carte. */
data class NearbyState(val center: Coordinate, val isAroundUser: Boolean, val departures: Remote<List<Departure>> = Remote.Loading)

/** Ce que le temps réel a apporté, tel que l'app l'affiche. */
class LiveData {
	val vehicles = Mirror(VehicleMarker::id)
	val stops = Mirror(StopMarker::ref)
	val journeys = mutableStateMapOf<String, JourneyState>()
	val linePaths = mutableStateMapOf<Int, List<List<Coordinate>>>()
	val lineAlerts = mutableStateMapOf<Int, List<ServiceAlert>>()
	val stopAlerts = mutableStateMapOf<String, List<ServiceAlert>>()
	private val boards = mutableStateMapOf<BoardKey, Remote<StopBoard>>()

	/** Sens dans lequel on consulte chaque arrêt : les départs, sauf mention contraire. */
	private val directions = mutableStateMapOf<String, BoardDirection>()

	/** Recherche de départs à proximité ; nulle quand personne ne la regarde. */
	var nearby by mutableStateOf<NearbyState?>(null)
		private set

	/**
	 * Chercher deux fois au même endroit garde la réponse : le serveur, lui, ne la renverrait pas. Ailleurs, les
	 * départs précédents restent affichés en attendant les nouveaux.
	 */
	fun searchNearby(center: Coordinate, isAroundUser: Boolean) {
		val current = nearby
		nearby = if (center == current?.center) current.copy(isAroundUser = isAroundUser)
		else NearbyState(center, isAroundUser, current?.departures as? Remote.Loaded ?: Remote.Loading)
	}

	fun stopNearby() {
		nearby = null
	}

	// MARK: Tableaux

	fun boardKey(ref: String) = BoardKey(ref, directions[ref] ?: BoardDirection.DEPARTURES)

	fun showBoard(key: BoardKey) {
		directions[key.ref] = key.direction
	}

	fun board(ref: String): Remote<StopBoard> = boards[boardKey(ref)] ?: Remote.Loading

	/** L'arrêt lui-même est le même dans les deux sens : à défaut du tableau consulté, l'autre le décrit. */
	fun describedBy(ref: String): StopBoard? = board(ref).value ?: BoardDirection.entries.firstNotNullOfOrNull { boards[BoardKey(ref, it)]?.value }

	// MARK: Réception

	fun connectionOpened() {
		vehicles.restart()
		stops.restart()
	}

	fun receive(message: ServerMessage) {
		message.markers?.let(vehicles::apply)
		message.stops?.let(stops::apply)
		message.linePaths.forEach { linePaths[it.lineId] = it.path?.coordinates.orEmpty() }
		message.lineAlerts.forEach { lineAlerts[it.lineId] = it.items }
		message.stopAlerts?.let { stopAlerts[it.ref] = it.items }
		message.journeyAlerts?.let { update -> updateJourney(update.journeyId) { copy(alerts = update.items) } }
		message.journeyPaths?.let { update ->
			if (update.paths != null) updateJourney(update.journeyId) { copy(path = JourneyPath(update.paths)) }
		}
		message.journey?.let { update ->
			updateJourney(update.id) {
				// Un nouveau tracé remplace l'ancien à son arrivée ; une course qui n'en a plus perd le sien.
				val hasLostPath = update.details != null && update.details.pathRef == null
				copy(details = details.updated(update.details), path = path.takeUnless { hasLostPath })
			}
		}
		message.stopDepartures?.let { update ->
			val key = BoardKey(update.ref, update.direction)
			boards[key] = (boards[key] ?: Remote.Loading).updated(update.departures)
		}
		message.nearbyDepartures?.let { update ->
			// Une réponse peut encore arriver pour le point précédent.
			val current = nearby?.takeIf { it.center == Coordinate(update.latitude, update.longitude) } ?: return@let
			nearby = current.copy(departures = Remote.of(update.departures?.departures))
		}
	}

	private fun updateJourney(id: String, change: JourneyState.() -> JourneyState) {
		journeys[id] = (journeys[id] ?: JourneyState()).change()
	}

	/** Réseaux dont il faut connaître les lignes pour afficher ce qui a été reçu. */
	fun neededNetworks(showsStopLines: Boolean): Set<Int> = buildSet {
		journeys.values.mapNotNullTo(this) { it.details.value?.networkId }
		for (board in boards.values.mapNotNull { it.value }) {
			addAll(board.stop.networkIds)
			board.departures.mapNotNullTo(this) { it.lineNetworkId }
		}
		nearby?.departures?.value.orEmpty().mapNotNullTo(this) { it.lineNetworkId }
		if (showsStopLines) stops.items.values.forEach { stop -> stop.stopPoints.forEach { point -> point.lines.mapTo(this) { it.networkId } } }
	}
}
