package fr.kevinbioj.bustracker.map

import android.content.res.Resources
import android.graphics.Typeface
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import fr.kevinbioj.bustracker.support.Coordinate
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.all
import org.maplibre.android.style.expressions.Expression.eq
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.has
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.iconAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.iconAnchor
import org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.PropertyFactory.iconOffset
import org.maplibre.android.style.layers.PropertyFactory.iconPadding
import org.maplibre.android.style.layers.PropertyFactory.symbolSortKey
import org.maplibre.android.style.layers.PropertyValue
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Geometry
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

internal const val SELECTED = "selected"

/** Un style chargé, et ce qu'on y pose. Il disparaît avec lui : le suivant repart d'une feuille blanche. */
class MapCanvas(
	private val style: Style,
	val typeface: Typeface,
) {
	private companion object {
		const val MAXIMUM_IMAGES = 3000
	}

	private val installedImages = HashSet<String>()

	private val usedImages = HashMap<String, Set<String>>()

	class FeatureBuilder internal constructor(private val geometry: Geometry) {
		private val properties = JsonObject()
		internal val images = ArrayList<MarkerImage>()

		fun set(name: String, value: String) = properties.addProperty(name, value)
		fun set(name: String, value: Number) = properties.addProperty(name, value)
		fun set(name: String, value: Boolean) = properties.addProperty(name, value)
		fun set(name: String, x: Float, y: Float) = properties.add(
			name,
			JsonArray().apply {
				add(x)
				add(y)
			},
		)
		fun set(name: String, image: MarkerImage) {
			images += image
			properties.addProperty(name, image.name)
		}

		fun label(image: MarkerImage, order: Int) {
			set("label", image)
			set("order", order)
		}

		internal fun build(): Feature = Feature.fromGeometry(geometry, properties)
	}

	fun addSource(name: String) = style.addSource(GeoJsonSource(name))

	fun show(source: String, features: List<FeatureBuilder>) {
		installImages(source, features.flatMap { it.images })
		style.getSourceAs<GeoJsonSource>(source)?.setGeoJson(FeatureCollection.fromFeatures(features.map { it.build() }))
	}

	private fun installImages(source: String, images: List<MarkerImage>) {
		val byName = images.associateBy { it.name }
		usedImages[source] = byName.keys
		if (installedImages.size > MAXIMUM_IMAGES) {
			val used = usedImages.values.flatten().toSet()
			val surplus = installedImages.filter { it !in used }
			surplus.forEach(style::removeImage)
			installedImages -= surplus.toSet()
		}
		val missing = byName.filterKeys { it !in installedImages }
		if (missing.isEmpty()) return
		style.addImages(HashMap(missing.mapValues { it.value.render(Resources.getSystem().displayMetrics) }))
		installedImages += missing.keys
	}
}

internal fun point(coordinate: Coordinate, build: MapCanvas.FeatureBuilder.() -> Unit) =
	MapCanvas.FeatureBuilder(Point.fromLngLat(coordinate.longitude, coordinate.latitude)).apply(build)

internal fun marker(coordinate: Coordinate, isSelected: Boolean, build: MapCanvas.FeatureBuilder.() -> Unit) = point(coordinate) {
	set(SELECTED, isSelected)
	build()
}

internal fun line(coordinates: List<Coordinate>, build: MapCanvas.FeatureBuilder.() -> Unit) =
	MapCanvas.FeatureBuilder(LineString.fromLngLats(coordinates.map { Point.fromLngLat(it.longitude, it.latitude) })).apply(build)

/** Image toujours dessinée, nommée par la propriété [image] ; les éléments qui n'en ont pas sont ignorés. */
internal fun icons(id: String, source: String, image: String, vararg properties: PropertyValue<*>, isSelected: Boolean? = null): SymbolLayer =
	SymbolLayer(id, source).withProperties(
		iconImage(get(image)), iconAllowOverlap(true), iconIgnorePlacement(true), iconPadding(0f), *properties,
	).withFilter(if (isSelected == null) has(image) else all(has(image), eq(get(SELECTED), isSelected)))

/** Libellé que la carte masque quand il en chevauche un autre ; le plus petit `order` passe le premier. */
internal fun labels(id: String, source: String, isSelected: Boolean, vararg properties: PropertyValue<*>): SymbolLayer =
	SymbolLayer(id, source).withProperties(
		iconImage(get("label")), iconAllowOverlap(false), iconIgnorePlacement(false), iconPadding(0f), symbolSortKey(get("order")), *properties,
	).withFilter(all(has("label"), eq(get(SELECTED), isSelected)))

internal fun sideLabels(id: String, source: String, isSelected: Boolean): SymbolLayer =
	labels(id, source, isSelected, iconAnchor(Property.ICON_ANCHOR_TOP_LEFT), iconOffset(get("offset")))

internal fun css(color: Int): String = "#%06X".format(color and 0xFFFFFF)
