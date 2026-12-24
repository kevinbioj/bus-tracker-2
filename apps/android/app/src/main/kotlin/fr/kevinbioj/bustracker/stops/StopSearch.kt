package fr.kevinbioj.bustracker.stops

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.LineBadge
import fr.kevinbioj.bustracker.catalog.Network
import fr.kevinbioj.bustracker.catalog.NetworkLogo
import fr.kevinbioj.bustracker.map.MapCamera
import fr.kevinbioj.bustracker.settings.FavoriteMark
import fr.kevinbioj.bustracker.settings.FavoriteRow
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.Endpoint
import fr.kevinbioj.bustracker.support.naturalOrder
import fr.kevinbioj.bustracker.ui.ListRow
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.semibold
import kotlinx.serialization.Serializable

/** Station trouvée par son nom. Un quai n'y figure que faute de station à laquelle le rattacher. */
@Serializable
data class StopResult(
	val ref: String,
	val name: String,
	/** Le réseau principal d'abord. */
	val networks: List<ServingNetwork>,
) {
	@Serializable
	data class ServingNetwork(val id: Int, val lines: List<Line>)
}

object StopSearch {
	private const val MINIMUM_LENGTH = 2

	/** Limite de l'API. */
	private const val MAXIMUM_REFS = 100

	/** En deçà, la carte montre trop de pays pour dire quels arrêts intéressent l'utilisateur. */
	private const val SURROUNDINGS_ZOOM = 8.0

	@Serializable
	private data class Response(val items: List<StopResult>)

	/** Les arrêts des environs de la carte d'abord. Vide si rien ne correspond, ou si le serveur ne répond pas. */
	suspend fun search(query: String, countries: Set<String>, viewport: MapCamera.Viewport?): List<StopResult> {
		if (query.trim().length < MINIMUM_LENGTH) return emptyList()
		val near = viewport?.takeIf { it.zoom >= SURROUNDINGS_ZOOM }?.viewpoint?.center
		return API.fetch(endpoint(query.trim(), countries, near))?.items.orEmpty()
	}

	/** Par nom ; nulles si le serveur ne répond pas. Une station qui n'existe plus manque à l'appel. */
	suspend fun describe(refs: Set<String>): List<StopResult>? {
		if (refs.isEmpty()) return emptyList()
		val endpoint = Endpoint.of<Response>("stops", query = refs.sorted().take(MAXIMUM_REFS).map { "ref" to it })
		return API.fetch(endpoint)?.items?.sortedWith(compareBy(naturalOrder) { it.name })
	}

	private fun endpoint(query: String, countries: Set<String>, near: Coordinate?) = Endpoint.of<Response>(
		"stops", "search",
		query = listOf("query" to query, "countryCodes" to countries.sorted().joinToString(",")) +
			near?.let { listOf("latitude" to it.latitude, "longitude" to it.longitude) }.orEmpty(),
	)
}

@Composable
fun StopResultRow(stop: StopResult) {
	val model = LocalModel.current
	val isFavorite = model.settings.isFavoriteStop(stop.ref)
	FavoriteRow(isFavorite, { model.settings.toggleFavoriteStop(stop.ref) }) { openMenu ->
		ListRow({ model.showOnMap(Route.Stop(stop.ref)) }, openMenu) {
			Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
				Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
					Text(stop.name, Modifier.weight(1f), style = Type.body.semibold)
					if (isFavorite) FavoriteMark()
				}
				for (network in stop.networks) NetworkLines(model.catalog.network(network.id), network.lines)
			}
		}
	}
}

private val BadgeHeight = 22.dp

/** Logo du réseau, filet, puis toutes ses lignes, sur autant de rangs qu'il en faut. */
@Composable
private fun NetworkLines(network: Network?, lines: List<Line>) {
	Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
		NetworkLogo(network, Modifier.size(44.dp, BadgeHeight))
		if (lines.isEmpty()) return@Row
		val rule = palette.separator
		FlowRow(
			Modifier.weight(1f)
				.drawBehind { drawLine(rule, Offset.Zero, Offset(0f, size.height), 1.dp.toPx()) }
				.padding(start = 9.dp),
			Arrangement.spacedBy(4.dp),
			Arrangement.spacedBy(4.dp),
		) {
			for (line in lines) LineBadge(line, BadgeHeight, 72.dp)
		}
	}
}
