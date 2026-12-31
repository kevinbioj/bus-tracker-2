package fr.kevinbioj.bustracker.widget

import fr.kevinbioj.bustracker.stops.Departure
import fr.kevinbioj.bustracker.support.naturalOrder

private val directions = listOf("OUTBOUND", "INBOUND")

fun splitByDirection(departures: List<Departure>, order: Comparator<String> = naturalOrder): List<List<Departure>> {
	val groups = mutableListOf<List<Int>>()
	for (index in departures.indices) {
		val (joined, others) = groups.partition { group -> group.any { areAlike(departures[it], departures[index]) } }
		groups.clear()
		groups += others
		groups.add(joined.flatten() + index)
	}
	fun directionOf(group: List<Int>) = group.firstNotNullOfOrNull { departures[it].direction }
	if (groups.mapNotNull(::directionOf).distinct().size > 1) {
		for (direction in directions) {
			val (joined, others) = groups.partition { directionOf(it) == direction }
			if (joined.isEmpty()) continue
			groups.clear()
			groups += others
			groups.add(joined.flatten())
		}
	}
	return groups
		.sortedWith(
			compareBy<List<Int>> { group -> directions.indexOf(directionOf(group)).takeIf { it >= 0 } ?: directions.size }
				.thenBy(order) { group -> group.mapNotNull { departures[it].destination }.minWithOrNull(order).orEmpty() },
		)
		.map { group -> group.sorted().map(departures::get) }
}

private fun areAlike(a: Departure, b: Departure): Boolean {
	if (a.direction != null && b.direction != null && a.direction != b.direction) return false
	return a.stopRef == b.stopRef || (a.destination != null && a.destination == b.destination)
}
