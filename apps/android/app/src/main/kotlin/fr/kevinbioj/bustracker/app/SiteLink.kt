package fr.kevinbioj.bustracker.app

import android.net.Uri
import androidx.core.net.toUri
import fr.kevinbioj.bustracker.support.Viewpoint

/** Adresses du site, que l'app sait ouvrir ; `?stop=` et `?nearby=1` lui sont propres. Liste dans le README. */
sealed interface SiteLink {
	data class Data(val route: TabRoute?) : SiteLink

	/** Les [lineIds] l'emportent sur [networkId] ; leur réseau à elles reste à trouver. */
	data class Map(val viewpoint: Viewpoint?, val route: SheetRoute?, val networkId: Int?, val lineIds: List<Int>) : SiteLink

	companion object {
		fun toStop(ref: String): Uri = "bustracker://?stop=${Uri.encode(ref)}".toUri()

		fun parse(link: Uri): SiteLink {
			// `bustracker://data/lines/8` ou `bustracker://bus-tracker.fr/data/lines/8`.
			val segments = listOfNotNull(link.host?.takeIf { it.isNotEmpty() }) + link.pathSegments
			val data = segments.take(2).indexOf("data")
			if (data >= 0) return Data(page(segments.getOrNull(data + 1), segments.getOrNull(data + 2)?.toIntOrNull()))

			fun ids(name: String) = link.getQueryParameter(name).orEmpty().split(",").mapNotNull { it.toIntOrNull() }
			return Map(
				viewpoint = Viewpoint.ofLongitudeLatitudeZoom(link.fragment.orEmpty().split(",").mapNotNull { it.toDoubleOrNull() }),
				route = if (link.getQueryParameter("nearby") != null) SheetRoute.Nearby
				else link.getQueryParameter("stop")?.let(SheetRoute::Stop) ?: link.getQueryParameter("marker-id")?.let(SheetRoute::Journey),
				networkId = ids("network-id").firstOrNull(),
				lineIds = ids("line-id"),
			)
		}

		private fun page(name: String?, id: Int?): TabRoute? = if (id == null) null else when (name) {
			"networks" -> TabRoute.Network(id)
			"lines" -> TabRoute.Line(id)
			"vehicles" -> TabRoute.Vehicle(id)
			else -> null
		}
	}
}
