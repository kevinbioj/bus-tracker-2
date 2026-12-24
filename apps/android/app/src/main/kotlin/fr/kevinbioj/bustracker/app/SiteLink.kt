package fr.kevinbioj.bustracker.app

import android.net.Uri
import fr.kevinbioj.bustracker.filter.MapFilter
import fr.kevinbioj.bustracker.support.Viewpoint

/** Adresses du site, que l'app sait ouvrir ; `?stop=` et `?nearby=1` lui sont propres. Liste dans le README. */
sealed interface SiteLink {
	/** [route] nulle : l'accueil des données. */
	data class Data(val route: Route?) : SiteLink

	/** Les [lineIds] l'emportent sur [networkId] ; leur réseau à elles reste à trouver. */
	data class Map(val viewpoint: Viewpoint?, val route: Route?, val networkId: Int?, val lineIds: List<Int>) : SiteLink

	companion object {
		fun parse(link: Uri): SiteLink {
			// `bustracker://data/lines/8` ou `bustracker://bus-tracker.fr/data/lines/8`.
			val segments = listOfNotNull(link.host?.takeIf { it.isNotEmpty() }) + link.pathSegments
			val data = segments.take(2).indexOf("data")
			if (data >= 0) return Data(page(segments.getOrNull(data + 1), segments.getOrNull(data + 2)?.toIntOrNull()))

			fun ids(name: String) = link.getQueryParameter(name).orEmpty().split(",").mapNotNull { it.toIntOrNull() }
			return Map(
				viewpoint = Viewpoint.ofLongitudeLatitudeZoom(link.fragment.orEmpty().split(",").mapNotNull { it.toDoubleOrNull() }),
				route = if (link.getQueryParameter("nearby") != null) Route.Nearby
				else link.getQueryParameter("stop")?.let(Route::Stop) ?: link.getQueryParameter("marker-id")?.let(Route::Journey),
				networkId = ids("network-id").firstOrNull(),
				lineIds = ids("line-id").take(MapFilter.MAXIMUM_LINES),
			)
		}

		private fun page(name: String?, id: Int?): Route? = if (id == null) null else when (name) {
			"networks" -> Route.Network(id)
			"lines" -> Route.Line(id)
			"vehicles" -> Route.Vehicle(id)
			else -> null
		}
	}
}
