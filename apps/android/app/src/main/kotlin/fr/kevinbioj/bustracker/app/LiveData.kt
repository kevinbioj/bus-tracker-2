package fr.kevinbioj.bustracker.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.kevinbioj.bustracker.data.Call
import fr.kevinbioj.bustracker.data.Departure
import fr.kevinbioj.bustracker.data.Journey
import fr.kevinbioj.bustracker.data.JourneyPath
import fr.kevinbioj.bustracker.data.ServerMessage
import fr.kevinbioj.bustracker.data.ServiceAlert
import fr.kevinbioj.bustracker.data.StopBoard
import fr.kevinbioj.bustracker.data.StopMarker
import fr.kevinbioj.bustracker.data.VehicleMarker
import fr.kevinbioj.bustracker.support.Coordinate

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

	fun apply(seq: Int, upsert: List<T>, remove: List<String>) {
		if (seq <= ignoredUntil) return
		val base = if (isOutdated) emptyMap() else items
		isOutdated = false
		this.seq = seq
		items = HashMap(base).apply {
			remove.forEach(::remove)
			upsert.forEach { put(key(it), it) }
		}
	}
}

/** Course consultée. [details] nul et [isMissing] vrai : elle n'est plus d'actualité. */
data class JourneyState(
	val details: Journey? = null,
	val path: JourneyPath? = null,
	val alerts: List<ServiceAlert> = emptyList(),
	val isMissing: Boolean = false,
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

data class BoardKey(val ref: String, val arrivals: Boolean)

/** Dernier tableau reçu d'un arrêt, conservé même si les suivants échouent. */
data class BoardState(val board: StopBoard? = null, val hasFailed: Boolean = false)

/** Départs autour de [center], position de l'utilisateur ou centre de la carte ; [departures] est nul tant qu'ils ne sont pas arrivés. */
data class NearbyState(val center: Coordinate, val isAroundUser: Boolean, val departures: List<Departure>? = null, val hasFailed: Boolean = false)

/** Ce que le temps réel a apporté, tel que l'app l'affiche. */
class LiveData {
	val vehicles = Mirror(VehicleMarker::id)
	val stops = Mirror(StopMarker::ref)
	val journeys = mutableStateMapOf<String, JourneyState>()
	val linePaths = mutableStateMapOf<Int, List<List<Coordinate>>>()
	val lineAlerts = mutableStateMapOf<Int, List<ServiceAlert>>()
	val stopAlerts = mutableStateMapOf<String, List<ServiceAlert>>()
	private val boards = mutableStateMapOf<BoardKey, BoardState>()

	/** Arrêts dont on consulte les arrivées plutôt que les départs. */
	private var arrivalStops by mutableStateOf(emptySet<String>())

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
		else NearbyState(center, isAroundUser, current?.departures)
	}

	fun stopNearby() {
		nearby = null
	}

	// MARK: Tableaux

	fun boardKey(ref: String) = BoardKey(ref, ref in arrivalStops)

	fun showArrivals(ref: String, isShown: Boolean) {
		arrivalStops = if (isShown) arrivalStops + ref else arrivalStops - ref
	}

	/** Tableau dans le sens consulté. */
	fun board(ref: String): BoardState = boards[boardKey(ref)] ?: BoardState()

	/** L'arrêt lui-même est le même dans les deux sens : à défaut du tableau consulté, l'autre le décrit. */
	fun describedBy(ref: String): StopBoard? {
		val key = boardKey(ref)
		return boards[key]?.board ?: boards[key.copy(arrivals = !key.arrivals)]?.board
	}

	// MARK: Réception

	fun connectionOpened() {
		vehicles.restart()
		stops.restart()
	}

	fun receive(message: ServerMessage) {
		message.markers?.let { vehicles.apply(it.seq, it.upsert, it.remove) }
		message.stops?.let { stops.apply(it.seq, it.upsert, it.remove) }
		message.linePaths?.forEach { linePaths[it.lineId] = it.path?.coordinates.orEmpty() }
		message.lineAlerts?.forEach { lineAlerts[it.lineId] = it.items }
		message.stopAlerts?.let { stopAlerts[it.ref] = it.items }
		message.journeyAlerts?.let { update -> updateJourney(update.journeyId) { copy(alerts = update.items) } }
		message.journeyPaths?.let { update ->
			if (update.paths != null) updateJourney(update.journeyId) { copy(path = JourneyPath(update.paths)) }
		}
		message.journey?.let { update ->
			val details = update.details
			updateJourney(update.id) {
				if (details == null) {
					copy(isMissing = true)
				} else {
					// Un nouveau tracé remplace l'ancien à son arrivée ; une course qui n'en a plus perd le sien.
					val hasLostPath = details.pathRef == null && this.details?.pathRef != null
					copy(details = details, isMissing = false, path = path.takeUnless { hasLostPath })
				}
			}
		}
		message.stopDepartures?.let { update ->
			val key = BoardKey(update.ref, update.direction == "arrivals")
			boards[key] = BoardState(update.departures ?: boards[key]?.board, hasFailed = update.departures == null)
		}
		message.nearbyDepartures?.let { update ->
			// Une réponse peut encore arriver pour le point précédent.
			val current = nearby?.takeIf { it.center == Coordinate(update.latitude, update.longitude) } ?: return@let
			nearby = current.copy(departures = update.departures?.departures, hasFailed = update.departures == null)
		}
	}

	private fun updateJourney(id: String, change: JourneyState.() -> JourneyState) {
		journeys[id] = (journeys[id] ?: JourneyState()).change()
	}

	/** Réseaux dont il faut connaître les lignes pour afficher ce qui a été reçu. */
	fun neededNetworks(showsStopLines: Boolean): Set<Int> = buildSet {
		journeys.values.mapNotNullTo(this) { it.details?.networkId }
		for ((board) in boards.values) {
			addAll(board?.stop?.networkIds.orEmpty())
			board?.departures.orEmpty().mapNotNullTo(this) { it.lineNetworkId }
		}
		nearby?.departures.orEmpty().mapNotNullTo(this) { it.lineNetworkId }
		if (!showsStopLines) return@buildSet
		for (stop in stops.items.values) {
			for (point in stop.stopPoints.orEmpty()) point.lines.orEmpty().mapTo(this) { it.networkId }
		}
	}
}
