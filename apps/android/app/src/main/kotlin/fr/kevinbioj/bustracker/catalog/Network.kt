package fr.kevinbioj.bustracker.catalog

import fr.kevinbioj.bustracker.support.Endpoint
import fr.kevinbioj.bustracker.support.Viewpoint
import fr.kevinbioj.bustracker.support.interfaceLocale
import fr.kevinbioj.bustracker.support.matches
import fr.kevinbioj.bustracker.support.searchWords
import java.time.ZoneId
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Region(
	val id: Int,
	@SerialName("name") private val defaultName: String,
	val sortOrder: Int,
	private val localizedNames: Map<String, String> = emptyMap(),
) {
	val name: String get() = localizedNames[interfaceLocale.language] ?: defaultName
}

data class RegionNetworks(val region: Region, val networks: List<Network>)

@Serializable
data class Operator(val id: Int, val name: String)

enum class ActivityLevel { LINE, JOURNEY, JOURNEY_CALLS }

/** Un mot plus court (« de », « en ») ne suffit pas à désigner un réseau. */
private const val MINIMUM_NAME_WORD_LENGTH = 3

/** Trop de réseaux les portent, surtout par leur autorité, pour qu'ils en désignent un. */
private val genericWords = setOf(
	"agglo", "agglomeration", "agglopole", "communaute", "communes", "departement", "eurometropole", "metropole", "mixte",
	"mobilites", "region", "sncf", "syndicat", "territoire", "territoires", "urbaine", "ville", "voyageurs",
	"bassin", "centre", "cote", "cœur", "france", "grand", "ile", "nord", "pays", "saint", "sud", "val",
	"avec", "des", "les", "sur",
)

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

	/**
	 * Ce que la recherche demande à ce réseau : « 15 » pour « LiA 15 » ou « 15 Le Havre ».
	 * Nul si elle ne le nomme pas, ou ne dit rien d'autre.
	 */
	fun requestIn(query: String): String? {
		val words = query.searchWords()
		val nameWords = "$name ${authority.orEmpty()}".searchWords().toSet()
		if (words.none { it.length >= MINIMUM_NAME_WORD_LENGTH && it in nameWords && it !in genericWords }) return null
		return words.filter { it !in nameWords }.joinToString(" ").ifEmpty { null }
	}
}

@Serializable
data class NetworkNote(val id: Int, val title: String, val content: String? = null)

@Serializable
data class DataSource(val license: License? = null) {
	@Serializable
	data class License(val name: String)
}

val Network?.zoneOrDefault: ZoneId get() = this?.zone ?: ZoneId.systemDefault()

object CatalogEndpoints {
	val networks = Endpoint.of<List<Network>>("networks")
	val regions = Endpoint.of<List<Region>>("regions")

	/** Lignes et exploitants compris. */
	fun network(id: Int) = Endpoint.of<Network>("networks", id, query = listOf("withDetails" to true))

	fun line(id: Int) = Endpoint.of<Line>("lines", id)

	fun notes(networkId: Int) = Endpoint.of<List<NetworkNote>>("networks", networkId, "notes")

	fun dataSources(networkId: Int) = Endpoint.of<List<DataSource>>("networks", networkId, "data-sources")
}
