package fr.kevinbioj.bustracker.support

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement

val json = Json {
	ignoreUnknownKeys = true
	coerceInputValues = true
	explicitNulls = false
}

/** Valeur facultative dont une forme inattendue ne doit pas invalider l'objet qui la porte. */
abstract class Lossy<T : Any>(private val serializer: KSerializer<T>) : KSerializer<T?> {
	@OptIn(ExperimentalSerializationApi::class)
	override val descriptor = SerialDescriptor("Lossy<${serializer.descriptor.serialName}>", JsonElement.serializer().descriptor)

	override fun deserialize(decoder: Decoder): T? {
		val input = decoder as JsonDecoder
		val element = input.decodeJsonElement()
		return runCatching { input.json.decodeFromJsonElement(serializer, element) }.getOrNull()
	}

	override fun serialize(encoder: Encoder, value: T?) = throw UnsupportedOperationException()
}
