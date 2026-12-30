package fr.kevinbioj.bustracker.journeys

import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.stops.Departure
import fr.kevinbioj.bustracker.support.Endpoint
import fr.kevinbioj.bustracker.support.Lossy
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class Girouette(
	val dimensions: Dimensions = Dimensions(),
	val ledColor: String? = null,
	val routeNumber: RouteNumber? = null,
	val pages: List<@Serializable(with = PageSerializer::class) Page> = emptyList(),
) {
	@Serializable
	data class Dimensions(val height: Double = 17.0, val rnWidth: Double = 32.0, val destinationWidth: Double = 160.0)

	@Serializable
	data class Bitmap(val width: Int, val height: Int, val palette: List<String>, val rows: List<String>)

	@Serializable
	data class RouteNumber(
		val text: String,
		val bitmap: Bitmap? = null,
		val font: String? = null,
		val flash: Boolean = false,
		val scroll: Boolean = false,
		val spacing: Double? = null,
		val backgroundColor: String? = null,
		val outlineColor: String? = null,
		val textColor: String? = null,
		val halfPattern: String? = null,
	)

	@Serializable
	data class TextLine(
		val text: String,
		val font: String? = null,
		val flash: Boolean = false,
		val scroll: Boolean = false,
		val inverted: Boolean = false,
		val spacing: Double? = null,
	)

	sealed interface Page {
		data class Lines(val lines: List<TextLine>) : Page
		data class Image(val bitmap: Bitmap, val flash: Boolean) : Page
	}

	/** Une page s'écrit comme une ligne seule, une liste de lignes ou une image. */
	object PageSerializer : KSerializer<Page> {
		override val descriptor: SerialDescriptor = buildClassSerialDescriptor("GirouettePage")
		override fun deserialize(decoder: Decoder): Page {
			val input = decoder as JsonDecoder
			val element = input.decodeJsonElement()
			return when {
				element is JsonArray -> Page.Lines(element.map { input.json.decodeFromJsonElement(TextLine.serializer(), it) })
				element is JsonObject && element["bitmap"] is JsonObject -> Page.Image(
					bitmap = input.json.decodeFromJsonElement(Bitmap.serializer(), element.getValue("bitmap")),
					flash = element["flash"]?.jsonPrimitive?.booleanOrNull ?: false,
				)
				else -> Page.Lines(listOf(input.json.decodeFromJsonElement(TextLine.serializer(), element)))
			}
		}
		override fun serialize(encoder: Encoder, value: Page) = throw UnsupportedOperationException()
	}
}

object LossyGirouette : Lossy<Girouette>(Girouette.serializer())

@Serializable
data class LineGirouette(@Serializable(with = LossyGirouette::class) val girouette: Girouette? = null)

fun Departure.girouette(): Endpoint<LineGirouette>? = lineId?.let { id ->
	Endpoint.of(
		"lines", id, "girouette",
		query = listOfNotNull(direction?.let { "direction" to it }, destination?.let { "destination" to it }),
	)
}

/** Girouette par défaut d'une course sans girouette personnalisée, d'après `vehicle-girouette.tsx`. */
fun automaticGirouette(line: Line?, destination: String): Girouette {
	val routeNumber = line?.let {
		val number = it.shortNumber
		val outline = when {
			it.textColor?.uppercase() == "FFFFFF" && it.color != null -> "000000"
			it.textColor == null && it.color == null -> null
			else -> "FFFFFF"
		}
		Girouette.RouteNumber(
			text = number,
			font = if (number.length <= 3) "1508SUPX" else "1407SUPX",
			scroll = number.length >= 5,
			spacing = if (number.length >= 4) 0.0 else 1.0,
			backgroundColor = it.color,
			outlineColor = outline,
			textColor = it.textColor,
		)
	}
	val font = if (destination.length <= 17) "1508SUPX" else if (destination.length <= 20) "1507SUPX" else "1407SUPX"
	val text = Girouette.TextLine(text = destination, font = font, scroll = destination.length >= 23)
	return Girouette(routeNumber = routeNumber, pages = listOf(Girouette.Page.Lines(listOf(text))))
}
