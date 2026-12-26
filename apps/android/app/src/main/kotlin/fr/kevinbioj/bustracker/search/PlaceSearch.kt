package fr.kevinbioj.bustracker.search

import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.Endpoint
import java.util.Locale
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Recherche de lieux et d'adresses par le service ouvert de l'IGN, qui se limite à la France. */
object PlaceSearch {
	data class Place(val title: String, val subtitle: String, val coordinate: Coordinate)

	@Serializable
	private data class Response(val results: List<Result> = emptyList())

	@Serializable
	private data class Result(val x: Double, val y: Double, val fulltext: String)

	/** Les lieux des environs de [near] d'abord. Vide si rien ne correspond, ou si le service ne répond pas. */
	suspend fun search(query: String, near: Coordinate?): List<Place> {
		if (query.trim().length < 3) return emptyList()
		val url = "https://data.geopf.fr/geocodage/completion/".toHttpUrl().newBuilder()
			.addQueryParameter("text", query.trim())
			.addQueryParameter("type", "PositionOfInterest,StreetAddress")
			.addQueryParameter("maximumResponses", "6")
			.apply { if (near != null) addQueryParameter("lonlat", near.rounded()) }
			.build()
		return API.fetch(Endpoint(url, Response.serializer()))?.results.orEmpty().map {
			Place(it.fulltext.substringBefore(","), it.fulltext.substringAfter(",", "").trim(), Coordinate(it.y, it.x))
		}.distinctBy { it.title to it.subtitle }
	}

	/** Au kilomètre près : inutile d'en dire plus à un service tiers. */
	private fun Coordinate.rounded() = "%.2f,%.2f".format(Locale.ROOT, longitude, latitude)
}
