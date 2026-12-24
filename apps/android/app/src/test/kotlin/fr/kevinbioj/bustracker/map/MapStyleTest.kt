package fr.kevinbioj.bustracker.map

import fr.kevinbioj.bustracker.support.json
import java.io.File
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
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

	private fun JsonObject.paint(property: String) = getValue("paint").jsonObject[property]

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
			"landuse_residential" to "fill-color", "landuse_pitch" to "fill-color", "landuse_track" to "fill-color",
			"landuse_cemetery" to "fill-color", "landuse_hospital" to "fill-color", "landuse_school" to "fill-color",
			"road_path_pedestrian" to "line-color", "water_name_point_label" to "text-color", "airport" to "text-color",
			"poi_r1" to "text-color", "natural_earth" to "raster-saturation",
		)
		for (appearance in appearances) {
			val original = layers(source(appearance))
			val built = layers(MapStyle.build(source(appearance), appearance))
			for ((id, property) in retouched) {
				assertNotEquals("$id ($appearance)", original.getValue(id).paint(property), built.getValue(id).paint(property))
			}
		}
	}

	@Test
	fun `ce qui encombrerait la carte en est retiré, et les rues commerçantes s'y ajoutent`() {
		for (appearance in appearances) {
			val original = layers(source(appearance)).keys
			val built = layers(MapStyle.build(source(appearance), appearance)).keys
			val removed = setOf("poi_transit", "road_area_pattern", "park_outline", "road_one_way_arrow", "road_one_way_arrow_opposite")
			assertEquals(removed, removed intersect original)
			assertEquals(emptySet<String>(), removed intersect built)
			assertEquals(setOf("landuse_shops"), built - original)
		}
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
