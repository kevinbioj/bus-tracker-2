package fr.kevinbioj.bustracker.map

import androidx.compose.runtime.snapshotFlow
import fr.kevinbioj.bustracker.data.JourneyPath
import fr.kevinbioj.bustracker.support.Coordinate
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.maplibre.android.style.expressions.Expression.eq
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.toColor
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineDasharray
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyValue

/** Tracés des lignes filtrées et de la course sélectionnée, dont le chemin déjà parcouru s'efface. */
internal class PathsLayer(private val content: MapContent, private val canvas: MapCanvas) {
	private companion object {
		const val LINES = "bt-lines"
		const val JOURNEY = "bt-path"
	}

	private enum class Role { LINE_CASING, LINE, CANCELLED_CASING, CANCELLED, CANCELLED_HATCH, PAST_CASING, PAST, FUTURE_CASING, FUTURE }

	private data class Progress(val path: JourneyPath, val share: Double, val colors: LineColors)

	private fun layer(source: String, role: Role, width: Float, vararg properties: PropertyValue<*>): LineLayer =
		LineLayer("bt-${role.name}", source).withProperties(
			lineColor(toColor(get("color"))), lineWidth(width), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND), *properties,
		).withFilter(eq(get("role"), role.name))

	/** Du dessous vers le dessus. */
	val all = listOf(
		layer(LINES, Role.LINE_CASING, 6f),
		layer(LINES, Role.LINE, 4f),
		layer(JOURNEY, Role.CANCELLED_CASING, 7f, lineOpacity(0.3f)),
		layer(JOURNEY, Role.CANCELLED, 5f),
		layer(JOURNEY, Role.CANCELLED_HATCH, 5f, lineCap(Property.LINE_CAP_BUTT), lineDasharray(arrayOf(1f, 1.4f))),
		layer(JOURNEY, Role.PAST_CASING, 7f, lineOpacity(0.3f)),
		layer(JOURNEY, Role.PAST, 4.5f, lineOpacity(0.3f)),
		layer(JOURNEY, Role.FUTURE_CASING, 7f),
		layer(JOURNEY, Role.FUTURE, 4.5f),
	)

	init {
		canvas.addSource(LINES)
		canvas.addSource(JOURNEY)
	}

	suspend fun run() = coroutineScope {
		launch {
			snapshotFlow { content.linePaths }.collect { lines ->
				canvas.show(
					LINES,
					lines.flatMap { line ->
						line.segments.flatMap { segment(it, Role.LINE_CASING to line.colors.stroke, Role.LINE to line.colors.fill) }
					},
				)
			}
		}
		snapshotFlow(::progress).collect { canvas.show(JOURNEY, it?.let(::features).orEmpty()) }
	}

	private fun progress(): Progress? {
		val (journey, path, colors) = content.journey ?: return null
		if (path == null || path.coordinates.size < 2) return null
		return Progress(path, path.progress(journey.coordinate, journey.position.distanceTraveled), colors)
	}

	private fun features(progress: Progress): List<MapCanvas.FeatureBuilder> {
		val (path, share, colors) = progress
		val (past, future) = path.split(share)
		return path.cancelled.flatMap {
			segment(it, Role.CANCELLED_CASING to "18181B", Role.CANCELLED to "FACC15", Role.CANCELLED_HATCH to "18181B")
		} + segment(past, Role.PAST_CASING to colors.stroke, Role.PAST to colors.fill) +
			segment(future, Role.FUTURE_CASING to colors.stroke, Role.FUTURE to colors.fill)
	}

	private fun segment(coordinates: List<Coordinate>, vararg strokes: Pair<Role, String>): List<MapCanvas.FeatureBuilder> {
		if (coordinates.size < 2) return emptyList()
		return strokes.map { (role, color) ->
			line(coordinates) {
				set("role", role.name)
				set("color", css(color, "#000000"))
			}
		}
	}
}
