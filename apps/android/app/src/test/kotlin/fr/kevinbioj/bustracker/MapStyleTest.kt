package fr.kevinbioj.bustracker

import fr.kevinbioj.bustracker.map.MapAppearance
import fr.kevinbioj.bustracker.map.MapStyle
import fr.kevinbioj.bustracker.support.json
import java.io.File
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Les styles appartiennent au site : y renommer une couche défait en silence ce que l'app en attend. */
class MapStyleTest {
	private val appearances = listOf(MapAppearance.LIGHT, MapAppearance.DARK)

	private fun source(appearance: MapAppearance) = File("../../client/public/map-styles", MapStyle.file(appearance)).readText()

	private fun layers(style: String): Map<String, JsonObject> =
		json.parseToJsonElement(style).jsonObject.getValue("layers").jsonArray.map { it.jsonObject }.associateBy { it.id }

	private val JsonObject.id get() = getValue("id").jsonPrimitive.content

	private fun JsonObject.color(property: String) = getValue("paint").jsonObject[property]?.jsonPrimitive?.contentOrNull

	@Test
	fun `les tracés ont une couche de noms sous laquelle passer`() {
		for (appearance in MapAppearance.entries) {
			assertTrue(MapStyle.FIRST_LABEL_LAYER in layers(MapStyle.build(source(appearance), appearance)))
		}
	}

	@Test
	fun `les couches reteintes existent dans les styles du site`() {
		val retouched = mapOf(
			"background" to "background-color", "water" to "fill-color", "park" to "fill-color", "landcover_wood" to "fill-color",
			"landcover_grass" to "fill-color", "building" to "fill-color", "road_minor" to "line-color", "road_motorway_casing" to "line-color",
			"road_major_rail" to "line-color", "highway-name-minor" to "text-color", "label_city" to "text-color",
		)
		for (appearance in appearances) {
			val original = layers(source(appearance))
			val built = layers(MapStyle.build(source(appearance), appearance))
			for ((id, property) in retouched) {
				assertNotEquals("$id ($appearance)", original.getValue(id).color(property), built.getValue(id).color(property))
			}
		}
	}

	@Test
	fun `les arrêts d'OpenStreetMap ne doublent pas les nôtres`() {
		assertTrue("poi_transit" in layers(source(appearances[0])))
		assertFalse("poi_transit" in layers(MapStyle.build(source(appearances[0]), appearances[0])))
	}

	@Test
	fun `en satellite, les photos couvrent le fond et rien d'autre`() {
		val appearance = MapAppearance.SATELLITE
		val built = layers(MapStyle.build(source(appearance), appearance))
		assertEquals(listOf("background", "orthophotos"), built.keys.take(2))
		assertTrue(built.values.none { it.getValue("type").jsonPrimitive.content == "fill" })
	}

	@Test
	fun `les pictogrammes viennent de l'app`() {
		val style = json.parseToJsonElement(MapStyle.build(source(appearances[0]), appearances[0])).jsonObject
		val urls = style.getValue("sprite").jsonArray.map { it.jsonObject.getValue("url").jsonPrimitive.content }
		assertTrue(urls.none { it.startsWith("/") })
		val local = urls.single { it.startsWith("asset://") }.removePrefix("asset://")
		assertTrue(File("../../client/public/map-styles", "$local.png").exists())
	}
}
