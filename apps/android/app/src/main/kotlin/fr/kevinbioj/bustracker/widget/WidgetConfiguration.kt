package fr.kevinbioj.bustracker.widget

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.catalog.Direction
import fr.kevinbioj.bustracker.stops.Departure
import fr.kevinbioj.bustracker.stops.terminusNames
import fr.kevinbioj.bustracker.support.json
import fr.kevinbioj.bustracker.support.naturalOrder
import fr.kevinbioj.bustracker.support.string
import java.time.Instant
import kotlinx.serialization.Serializable

@Serializable
data class LineDirection(
	val line: Int,
	val platforms: List<String> = emptyList(),
	val destinations: List<String> = emptyList(),
	val direction: Direction? = null,
) {
	val id: String get() = listOf(line, platforms.firstOrNull().orEmpty(), direction?.name.orEmpty()).joinToString("|")

	val label: String
		get() = terminusNames(destinations).values.distinct().sortedWith(naturalOrder).joinToString(" / ")
			.ifEmpty { string(R.string.all_directions) }

	fun includes(departure: Departure): Boolean =
		departure.lineId == line && (direction == null || departure.direction == null || departure.direction == direction)

	companion object {
		fun of(line: Int, departures: List<Departure>): List<LineDirection> {
			val groups = splitByDirection(departures.filter { !it.temporary && it.destination != null })
			if (groups.isEmpty()) return listOf(LineDirection(line))
			val platforms = groups.map { group -> group.map { it.stopRef }.toSet() }
			return groups.mapIndexed { index, group ->
				val isShared = platforms.withIndex().any { (other, refs) -> other != index && refs.any { it in platforms[index] } }
				LineDirection(
					line, platforms[index].sorted(), group.mapNotNull { it.destination }.distinct().sortedWith(naturalOrder),
					if (isShared) group.firstNotNullOfOrNull { it.direction } else null,
				)
			}
		}
	}
}

@Serializable
data class WidgetConfiguration(val stop: String, val line: Int? = null, val directions: List<LineDirection> = emptyList())

class WidgetConfigurations(context: Context) {
	private val preferences = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)

	private fun configurationKey(id: Int) = "configuration-$id"
	private fun refreshKey(id: Int) = "next-refresh-$id"

	var publishedPreviews: String?
		get() = preferences.getString(PREVIEWS_KEY, null)
		set(version) = preferences.edit { putString(PREVIEWS_KEY, version) }

	operator fun get(id: Int): WidgetConfiguration? =
		preferences.getString(configurationKey(id), null)?.let { runCatching { json.decodeFromString<WidgetConfiguration>(it) }.onFailure { Log.w("Widgets", "Configuration illisible", it) }.getOrNull() }

	operator fun set(id: Int, configuration: WidgetConfiguration) = preferences.edit {
		putString(configurationKey(id), json.encodeToString(configuration))
		remove(refreshKey(id))
	}

	fun nextRefresh(id: Int): Instant = Instant.ofEpochMilli(preferences.getLong(refreshKey(id), 0))

	fun setNextRefresh(id: Int, date: Instant) = preferences.edit { putLong(refreshKey(id), date.toEpochMilli()) }

	fun remove(ids: Collection<Int>) = preferences.edit {
		for (id in ids) {
			remove(configurationKey(id))
			remove(refreshKey(id))
		}
	}

	fun move(ids: List<Pair<Int, Int>>) {
		val moved = ids.mapNotNull { (old, new) -> this[old]?.let { new to it } }
		remove(ids.map { it.first })
		for ((id, configuration) in moved) this[id] = configuration
	}

	private companion object {
		const val PREVIEWS_KEY = "published-previews"
	}
}
