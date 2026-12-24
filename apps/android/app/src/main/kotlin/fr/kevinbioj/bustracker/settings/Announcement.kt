package fr.kevinbioj.bustracker.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.Endpoint
import fr.kevinbioj.bustracker.support.Timestamp
import kotlinx.serialization.Serializable

@Serializable
data class Announcement(
	val id: Int,
	val title: String,
	val content: String? = null,
	private val type: String,
	private val publishedAt: Timestamp? = null,
	private val updatedAt: Timestamp,
) {
	val isOutage: Boolean get() = type == "OUTAGE"
	val date: Timestamp get() = publishedAt ?: updatedAt
}

class Announcements {
	var items by mutableStateOf(emptyList<Announcement>())
		private set

	suspend fun load() {
		API.fetch(Endpoint.of<List<Announcement>>("announcements"))?.let { items = it }
	}
}
