package fr.kevinbioj.bustracker.filter

import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.journeys.PositionKind
import fr.kevinbioj.bustracker.journeys.VehicleMarker
import fr.kevinbioj.bustracker.journeys.query
import fr.kevinbioj.bustracker.support.Bounds
import fr.kevinbioj.bustracker.support.Endpoint
import kotlinx.serialization.Serializable

/** [lineIds] vide : le réseau entier. */
@ConsistentCopyVisibility
data class MapFilter private constructor(val networkId: Int, val lineIds: List<Int>) {
	val isByLine: Boolean get() = lineIds.isNotEmpty()

	companion object {
		/** Limite du protocole temps réel : au-delà, le serveur refuse le message et coupe la connexion. */
		const val MAXIMUM_LINES = 50

		/** Les mêmes lignes font le même filtre, dans quelque ordre qu'elles viennent. */
		operator fun invoke(networkId: Int, lineIds: Collection<Int> = emptyList()): MapFilter =
			MapFilter(networkId, lineIds.distinct().take(MAXIMUM_LINES).sorted())

		/** N'afficher que cette ligne ; nul si son réseau est inconnu. */
		fun of(line: Line): MapFilter? = line.networkId?.let { MapFilter(it, setOf(line.id)) }
	}
}

@Serializable
data class MarkersResponse(val items: List<VehicleMarker>)

/** Tous les véhicules qui passent le filtre, où qu'ils soient. */
fun markersEndpoint(filter: MapFilter, kinds: Set<PositionKind>) = Endpoint.of<MarkersResponse>(
	"vehicle-journeys", "markers",
	query = Bounds.WORLD.sides + ("networkId" to filter.networkId) + filter.lineIds.map { "lineId" to it } + kinds.query(),
)

/** Emprise des tracés de ce que montre le filtre ; en erreur si aucun n'est connu. */
fun pathBoundsEndpoint(filter: MapFilter) =
	Endpoint.of<Bounds>("networks", filter.networkId, "bounds", query = filter.lineIds.map { "lineId" to it })
