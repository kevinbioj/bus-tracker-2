package fr.kevinbioj.bustracker.catalog

import fr.kevinbioj.bustracker.support.Endpoint
import fr.kevinbioj.bustracker.support.Viewpoint
import fr.kevinbioj.bustracker.support.matches
import java.time.ZoneId
import kotlinx.serialization.Serializable

@Serializable
data class Region(val id: Int, val name: String, val sortOrder: Int)

@Serializable
data class Operator(val id: Int, val name: String)

/** Précision de l'historique d'un réseau. */
enum class ActivityLevel { LINE, JOURNEY, JOURNEY_CALLS }

@Serializable
data class Network(
	val id: Int,
	val name: String,
	val authority: String? = null,
	private val countryCode: String? = null,
	private val timezone: String? = null,
	val logoHref: String? = null,
	val darkModeLogoHref: String? = null,
	val color: String? = null,
	val hasVehiclesFeature: Boolean,
	val activityLevel: ActivityLevel = ActivityLevel.LINE,
	val regionId: Int? = null,
	private val embedMapCenter: List<Double> = emptyList(),
	val operators: List<Operator> = emptyList(),
	/** Nulles tant que le réseau n'est connu que par la liste des réseaux. */
	val lines: List<Line>? = null,
) {
	val zone: ZoneId get() = timezone?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()
	val country: String get() = countryCode ?: "FR"
	val viewpoint: Viewpoint? get() = Viewpoint.ofLongitudeLatitudeZoom(embedMapCenter)

	fun logoHref(isDark: Boolean): String? = if (isDark) darkModeLogoHref ?: logoHref else logoHref

	fun matches(query: String): Boolean = "$name ${authority.orEmpty()}".matches(query)
}

val Network?.zoneOrDefault: ZoneId get() = this?.zone ?: ZoneId.systemDefault()

object CatalogEndpoints {
	val networks = Endpoint.of<List<Network>>("networks")
	val regions = Endpoint.of<List<Region>>("regions")

	/** Lignes et exploitants compris. */
	fun network(id: Int) = Endpoint.of<Network>("networks", id, query = listOf("withDetails" to true))

	fun line(id: Int) = Endpoint.of<Line>("lines", id)
}
