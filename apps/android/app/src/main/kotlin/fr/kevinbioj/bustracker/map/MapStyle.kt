package fr.kevinbioj.bustracker.map

import android.content.Context
import fr.kevinbioj.bustracker.support.json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Fond de carte : le style du site, livré avec l'app, ramené aux teintes effacées du plan de la version iOS pour
 * que les véhicules ressortent. En satellite, ses routes et ses noms se posent sur les photos de l'IGN.
 */
object MapStyle {
	const val FIRST_LABEL_LAYER = "waterway_line_label"

	private const val ORTHOPHOTOS = "https://data.geopf.fr/wmts?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0" +
		"&LAYER=ORTHOIMAGERY.ORTHOPHOTOS&STYLE=normal&FORMAT=image/jpeg&TILEMATRIXSET=PM" +
		"&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}"

	fun credits(appearance: MapAppearance): String =
		if (appearance == MapAppearance.SATELLITE) "© IGN · OpenStreetMap" else "© OpenStreetMap · OpenMapTiles"

	private class Palette(
		val land: String, val water: String, val green: String, val wood: String, val residential: String, val hospital: String,
		val school: String, val shops: String, val building: String, val buildingEdge: String, val road: String,
		val casing: String, val path: String, val rail: String, val street: String, val place: String, val waterName: String,
		val halo: String,
	)

	private val light = Palette(
		land = "#F6F6F2", water = "#A6DDF5", green = "#DCEFD0", wood = "#D3E8C6", residential = "#F3F3EF", hospital = "#FBE8E6",
		school = "#F2EFE6", shops = "#FEF1DA", building = "#ECECE8", buildingEdge = "#E0E0DB", road = "#FFFFFF",
		casing = "#D9D9D3", path = "#E6E4DC", rail = "#CFCFCB", street = "#7D7D7D", place = "#5A5A5A", waterName = "#4F9CC4",
		halo = "#FFFFFF",
	)

	private val dark = Palette(
		land = "#1B2534", water = "#15385A", green = "#123B39", wood = "#16383A", residential = "#1D2737", hospital = "#33283C",
		school = "#262B3D", shops = "#28263C", building = "#262F42", buildingEdge = "#1A2331", road = "#3A4858",
		casing = "#18212E", path = "#33404F", rail = "#3F4A59", street = "#98A3B3", place = "#C5CCD6", waterName = "#6FA5CF",
		halo = "#18212E",
	)

	/** Des repères seulement : commerces et arrêts d'OpenStreetMap disputeraient la place à nos propres arrêts. */
	private val landmarks = mapOf(
		"hospital" to "#D9534F", "college" to "#9C7A5B", "stadium" to "#4C9A5B", "museum" to "#C2559A", "castle" to "#C2559A",
		"park" to "#4C9A5B", "attraction" to "#C2559A", "zoo" to "#4C9A5B",
	)

	fun load(context: Context, appearance: MapAppearance): String =
		build(context.assets.open(file(appearance)).use { it.readBytes().decodeToString() }, appearance)

	fun file(appearance: MapAppearance): String = if (appearance.isDark) "liberty-fr-dark.json" else "liberty-fr.json"

	fun build(style: String, appearance: MapAppearance): String {
		val isSatellite = appearance == MapAppearance.SATELLITE
		val base = json.parseToJsonElement(style).jsonObject
		val palette = if (appearance.isDark) dark else light

		val layers = base.getValue("layers").jsonArray.map { it.jsonObject }
			.mapNotNull { restyle(it, palette) }
			.flatMap { layer -> if (isSatellite) satellite(layer) else if (layer.id == "landuse_school") listOf(shops(palette), layer) else listOf(layer) }

		val sources = base.getValue("sources").jsonObject.toMutableMap()
		if (isSatellite) {
			sources["orthophotos"] = element(
				"""{"type":"raster","tileSize":256,"maxzoom":19,"tiles":["$ORTHOPHOTOS"]}""",
			)
		}
		// Les adresses relatives des pictogrammes valent pour le site ; ici, ils sont livrés avec l'app.
		val sprite = JsonArray(
			base.getValue("sprite").jsonArray.map { entry ->
				val url = entry.jsonObject.getValue("url").jsonPrimitive.content
				JsonObject(entry.jsonObject + ("url" to JsonPrimitive(url.replace("/map-styles/", "asset://"))))
			},
		)
		return JsonObject(
			base - "state" + mapOf("sources" to JsonObject(sources), "layers" to JsonArray(layers), "sprite" to sprite),
		).toString()
	}

	private val JsonObject.id: String get() = getValue("id").jsonPrimitive.content
	private val JsonObject.type: String get() = getValue("type").jsonPrimitive.content

	private fun element(text: String): JsonElement = json.parseToJsonElement(text)

	private fun JsonObject.with(section: String, vararg values: Pair<String, JsonElement>): JsonObject {
		val current = this[section]?.jsonObject ?: JsonObject(emptyMap())
		return JsonObject(this + (section to JsonObject(current + values)))
	}

	private fun JsonObject.paint(vararg colors: Pair<String, String>) =
		with("paint", *colors.map { (name, color) -> name to JsonPrimitive(color) }.toTypedArray())

	private fun JsonObject.without(property: String) =
		JsonObject(this + ("paint" to JsonObject(getValue("paint").jsonObject - property)))

	private fun JsonObject.opaque(property: String) = with("paint", property to JsonPrimitive(1))

	/** Rues commerçantes, que le style du site ne distingue pas. */
	private fun shops(palette: Palette) = element(
		"""{"id":"landuse_shops","type":"fill","source":"openmaptiles","source-layer":"landuse","minzoom":12,
			"filter":["match",["get","class"],["commercial","retail"],true,false],"paint":{"fill-color":"${palette.shops}"}}""",
	).jsonObject

	private fun restyle(layer: JsonObject, palette: Palette): JsonObject? {
		val id = layer.id
		return when {
			id == "poi_transit" || id == "road_area_pattern" || id == "park_outline" || id.startsWith("road_one_way") -> null
			id.startsWith("poi_r") -> landmark(layer, palette)
			id == "background" -> layer.paint("background-color" to palette.land)
			id == "natural_earth" -> layer.with(
				"paint", "raster-opacity" to element("""["interpolate",["linear"],["zoom"],0,0.5,6,0]"""), "raster-saturation" to JsonPrimitive(-0.3),
			)
			id == "water" -> layer.paint("fill-color" to palette.water)
			id == "park" -> layer.paint("fill-color" to palette.green, "fill-outline-color" to palette.green).opaque("fill-opacity")
			id == "landcover_wood" -> layer.paint("fill-color" to palette.wood).opaque("fill-opacity")
			id in setOf("landcover_grass", "landuse_pitch", "landuse_track", "landuse_cemetery") ->
				layer.paint("fill-color" to palette.green).opaque("fill-opacity")
			id == "landuse_residential" -> layer.paint("fill-color" to palette.residential)
			id == "landuse_hospital" -> layer.paint("fill-color" to palette.hospital)
			id == "landuse_school" -> layer.paint("fill-color" to palette.school)
			id == "building" -> layer.paint("fill-color" to palette.building, "fill-outline-color" to palette.buildingEdge)
			id.startsWith("waterway_") && layer.type == "line" -> layer.paint("line-color" to palette.water)
			layer.type == "line" && ("rail" in id) -> layer.paint("line-color" to palette.rail)
			layer.type == "line" && id.endsWith("_casing") -> layer.paint("line-color" to palette.casing)
			layer.type == "line" && id.endsWith("path_pedestrian") -> layer.paint("line-color" to palette.path).without("line-dasharray")
			layer.type == "line" && roads.any(id::startsWith) -> layer.paint("line-color" to palette.road)
			layer.type == "symbol" && (id.startsWith("water_name") || id == FIRST_LABEL_LAYER) ->
				layer.paint("text-color" to palette.waterName, "text-halo-color" to palette.halo)
			// Petites capitales espacées, comme sur le plan d'Apple.
			id.startsWith("highway-name") ->
				layer.paint("text-color" to palette.street, "text-halo-color" to palette.halo).with(
					"layout",
					"text-transform" to JsonPrimitive("uppercase"),
					"text-letter-spacing" to JsonPrimitive(0.08),
					"text-size" to element("""["interpolate",["linear"],["zoom"],13,9,17,11.5]"""),
				)
			id == "airport" -> layer.paint("text-color" to palette.street, "text-halo-color" to palette.halo)
			id.startsWith("label_") -> layer.paint("text-color" to palette.place, "text-halo-color" to palette.halo)
			else -> layer
		}
	}

	private val roads = listOf("road_", "bridge_", "tunnel_")

	private fun landmark(layer: JsonObject, palette: Palette): JsonObject {
		val classes = landmarks.keys.joinToString(",") { "\"$it\"" }
		val colors = landmarks.entries.joinToString(",") { (name, color) -> "\"$name\",\"$color\"" }
		val filter = JsonArray(
			listOf(JsonPrimitive("all"), layer.getValue("filter"), element("""["match",["get","class"],[$classes],true,false]""")),
		)
		return JsonObject(layer + ("filter" to filter)).with(
			"paint",
			"text-color" to element("""["match",["get","class"],$colors,"${palette.street}"]"""),
			"text-halo-color" to JsonPrimitive(palette.halo),
		)
	}

	private fun satellite(layer: JsonObject): List<JsonObject> = when {
		layer.type == "background" ->
			listOf(layer, element("""{"id":"orthophotos","type":"raster","source":"orthophotos"}""").jsonObject)
		layer.type == "symbol" -> listOf(layer.paint("text-color" to "#FFFFFF", "text-halo-color" to "#000000").takeUnless { "shield" in layer.id } ?: layer)
		layer.id.startsWith("boundary") -> listOf(layer)
		layer.type == "line" && roads.any(layer.id::startsWith) && !layer.id.endsWith("_casing") && "rail" !in layer.id ->
			listOf(layer.paint("line-color" to "#FFFFFF").with("paint", "line-opacity" to JsonPrimitive(0.3)))
		else -> emptyList()
	}
}
