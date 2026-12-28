package fr.kevinbioj.bustracker.map

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import fr.kevinbioj.bustracker.journeys.JourneyPath
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.Hue
import fr.kevinbioj.bustracker.support.LineColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.style.expressions.Expression.eq
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.toColor
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineDasharray
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineOffset
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.visibility
import org.maplibre.android.style.layers.PropertyValue

/** Tracés des lignes filtrées et de la course sélectionnée, dont le chemin déjà parcouru s'efface. */
internal class PathsLayer(
	private val content: MapContent, private val canvas: MapCanvas,
	/** Prime sur la position publiée : le véhicule qui glisse n'y est pas encore. */
	private val glidingProgress: () -> Double?,
	/** Vrai quand les véhicules, trop nombreux, ne sont plus que des points. */
	private val showsDots: () -> Boolean,
) {
	companion object {
		private const val LINES = "bt-lines"
		private const val JOURNEY = "bt-path"
		const val LINE_WIDTH = 4f
		private const val CANCELLED_COLOR = 0xFFFACC15.toInt()
	}

	/** Lignes filtrées telles que dessinées : leurs stations s'y posent. */
	var bundle by mutableStateOf<List<BundledLine>>(emptyList())
		private set

	private enum class Role { LINE_CASING, LINE, CANCELLED_CASING, CANCELLED, CANCELLED_HATCH, PAST_CASING, PAST, FUTURE_CASING, FUTURE }

	private data class Progress(val path: JourneyPath, val share: Double, val colors: LineColors)

	private fun layer(source: String, role: Role, width: Float, vararg properties: PropertyValue<*>, suffix: String = ""): LineLayer =
		LineLayer("bt-${role.name}$suffix", source).withProperties(
			lineColor(toColor(get("color"))), lineWidth(width), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND), *properties,
		).withFilter(eq(get("role"), role.name))

	/** Du dessous vers le dessus, comme [journey]. */
	val lines = listOf(
		layer(LINES, Role.LINE_CASING, 6f, lineOffset(get("offset"))),
		layer(LINES, Role.LINE, LINE_WIDTH, lineOffset(get("offset"))),
	)
	val journey = journeyLayers("")

	/** Le même tracé, à poser par-dessus les points des véhicules, qui le noieraient. */
	val journeyAboveDots = journeyLayers("-above-dots")

	private fun journeyLayers(suffix: String) = listOf(
		layer(JOURNEY, Role.CANCELLED_CASING, 7f, lineOpacity(0.3f), suffix = suffix),
		layer(JOURNEY, Role.CANCELLED, 5f, suffix = suffix),
		layer(JOURNEY, Role.CANCELLED_HATCH, 5f, lineCap(Property.LINE_CAP_BUTT), lineDasharray(arrayOf(1f, 1.4f)), suffix = suffix),
		layer(JOURNEY, Role.PAST_CASING, 7f, lineOpacity(0.3f), suffix = suffix),
		layer(JOURNEY, Role.PAST, 4.5f, lineOpacity(0.3f), suffix = suffix),
		layer(JOURNEY, Role.FUTURE_CASING, 7f, suffix = suffix),
		layer(JOURNEY, Role.FUTURE, 4.5f, suffix = suffix),
	)

	init {
		canvas.addSource(LINES)
		canvas.addSource(JOURNEY)
	}

	suspend fun run() = coroutineScope {
		launch {
			snapshotFlow { content.linePaths }.collectLatest { lines ->
				val bundled = withContext(Dispatchers.Default) { lines.zip(LineBundle.paths(lines.map { it.segments }), ::BundledLine) }
				canvas.show(LINES, withContext(Dispatchers.Default) { features(bundled) })
				bundle = bundled
			}
		}
		launch {
			snapshotFlow(showsDots).collect { isAbove ->
				journey.forEach { it.setProperties(visibility(if (isAbove) Property.NONE else Property.VISIBLE)) }
				journeyAboveDots.forEach { it.setProperties(visibility(if (isAbove) Property.VISIBLE else Property.NONE)) }
			}
		}
		snapshotFlow(::progress).collect { canvas.show(JOURNEY, it?.let(::features).orEmpty()) }
	}

	private fun progress(): Progress? {
		val (journey, path, colors) = content.journey ?: return null
		if (path == null || path.coordinates.size < 2) return null
		return Progress(path, glidingProgress() ?: path.progress(journey.position.coordinate, journey.position.distanceTraveled), colors)
	}

	private fun features(lines: List<BundledLine>): List<MapCanvas.FeatureBuilder> =
		lines.flatMap { bundled ->
			val colors = bundled.line.colors
			bundled.paths.flatMap { path ->
				segment(path.coordinates, Role.LINE_CASING to colors.foreground, Role.LINE to colors.background)
					.onEach { it.set("offset", path.rank * LINE_WIDTH) }
			}
		}

	private fun features(progress: Progress): List<MapCanvas.FeatureBuilder> {
		val (path, share, colors) = progress
		val (past, future) = path.split(share)
		return path.cancelled.flatMap {
			segment(it, Role.CANCELLED_CASING to Hue.INK, Role.CANCELLED to CANCELLED_COLOR, Role.CANCELLED_HATCH to Hue.INK)
		} + segment(past, Role.PAST_CASING to colors.foreground, Role.PAST to colors.background) +
			segment(future, Role.FUTURE_CASING to colors.foreground, Role.FUTURE to colors.background)
	}

	private fun segment(coordinates: List<Coordinate>, vararg strokes: Pair<Role, Int>): List<MapCanvas.FeatureBuilder> {
		if (coordinates.size < 2) return emptyList()
		return strokes.map { (role, color) ->
			line(coordinates) {
				set("role", role.name)
				set("color", css(color))
			}
		}
	}
}
