package fr.kevinbioj.bustracker.journeys

import fr.kevinbioj.bustracker.alerts.ServiceAlert
import fr.kevinbioj.bustracker.support.Remote

/** Ce que le temps réel a apporté sur une course. */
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
