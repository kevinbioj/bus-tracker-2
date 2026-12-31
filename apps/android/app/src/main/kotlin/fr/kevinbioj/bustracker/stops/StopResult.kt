package fr.kevinbioj.bustracker.stops

import fr.kevinbioj.bustracker.catalog.Direction
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.support.Coordinate
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KeepGeneratedSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

/** Station trouvée par son nom. Un quai n'y figure que faute de station à laquelle le rattacher. */
@Serializable
data class StopResult(
	val ref: String,
	val name: String,
	/** Dans l'ordre d'affichage. */
	val networks: List<ServingNetwork>,
	val platformCode: String? = null,
	val temporary: Boolean = false,
	private val latitude: Double? = null,
	private val longitude: Double? = null,
) {
	@Serializable
	data class ServingNetwork(val id: Int, val lines: List<ServedLine>)

	val coordinate: Coordinate? get() = latitude?.let { latitude -> longitude?.let { Coordinate(latitude, it) } }

	val hasDestinations: Boolean get() = networks.any { network -> network.lines.any { it.directions.isNotEmpty() } }

	val services: List<Service>
		get() = networks.flatMap { network ->
			network.lines.flatMap { (line, directions) ->
				if (directions.isEmpty()) listOf(Service(network.id, line, "", isInbound = false))
				else directions.map { Service(network.id, line, it.label, it.direction == Direction.INBOUND) }
			}
		}
}

@OptIn(ExperimentalSerializationApi::class)
@KeepGeneratedSerializer
@Serializable(with = ServedLineSerializer::class)
data class ServedLine(val line: Line, val directions: List<LineDestinations> = emptyList())

private object ServedLineSerializer : JsonTransformingSerializer<ServedLine>(ServedLine.generatedSerializer()) {
	override fun transformDeserialize(element: JsonElement): JsonElement = buildJsonObject {
		put("line", element)
		element.jsonObject["directions"]?.let { put("directions", it) }
	}
}

@Serializable
data class LineDestinations(val direction: Direction? = null, private val destinations: List<String>) {
	val label: String
		get() {
			val names = terminusNames(destinations)
			return destinations.map(names::getValue).distinct().joinToString(" / ")
		}
}

data class Service(val networkId: Int, val line: Line, val destination: String, val isInbound: Boolean)

private val platformSuffix = Regex(" [A-Z]$")

fun terminusNames(destinations: Collection<String>): Map<String, String> {
	val variants = destinations.distinct().groupBy { it.replace(platformSuffix, "") }
	return variants.flatMap { (name, group) -> group.map { it to if (group.size > 1) name else it } }.toMap()
}
