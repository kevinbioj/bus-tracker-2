package fr.kevinbioj.bustracker.map

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.Hue
import fr.kevinbioj.bustracker.support.Viewpoint
import fr.kevinbioj.bustracker.support.tick
import kotlin.coroutines.resume
import kotlin.math.hypot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

/**
 * Tient la carte et tout ce qui y est posé. Les marqueurs ne passent pas par Compose : ce sont des couches de la
 * carte, qui suivent [content] chacune de leur côté.
 */
class MapController(
	private val context: Context,
	private val scope: CoroutineScope,
	private val content: MapContent,
	start: Viewpoint,
	private val onTap: (Target?) -> Unit,
	onUserMove: () -> Unit,
	onFollowedZoom: (Double) -> Unit,
) : DefaultLifecycleObserver {
	sealed interface Target {
		data class Vehicle(val id: String, val coordinate: Coordinate) : Target
		data class Stop(val ref: String, val coordinate: Coordinate) : Target

		/** Arrêt de la course affichée. */
		data class Call(val stopRef: String, val coordinate: Coordinate) : Target
	}

	private companion object {
		/** Rayon, en dp, dans lequel un marqueur est touché. */
		const val TOUCH_RADIUS = 24.0

		/** Avance, en dp, de ce qui prime à distance comparable. */
		const val ADVANTAGE = 6.0
	}

	val mapView: MapView
	val camera: MapCamera
	private val typeface = context.resources.getFont(R.font.achemine_bold)
	private var isDisplayed by mutableStateOf(false)
	private var calls: PathStopsLayer? = null
	private var lineStops: PathStopsLayer? = null
	private var vehicles: VehiclesLayer? = null

	init {
		MapLibre.getInstance(context)
		val options = MapLibreMapOptions.createFromAttributes(context)
			// Une texture, et non une surface : la barre d'onglets et la feuille en montrent le flou.
			.textureMode(true)
			.tiltGesturesEnabled(false)
			.attributionEnabled(false)
			.logoEnabled(false)
			.compassEnabled(false)
			.foregroundLoadColor(android.graphics.Color.TRANSPARENT)
		mapView = MapView(context, options)
		mapView.onCreate(null)
		camera = MapCamera(mapView, scope, start, { content.coveredHeight }, onUserMove, onFollowedZoom)
		mapView.getMapAsync { map ->
			camera.attach(map)
			map.addOnMapClickListener {
				if (!content.isReservedToJourney) select(map, it)
				true
			}
			scope.launch { snapshotFlow { content.isReservedToJourney }.collectLatest(camera::reserve) }
			scope.launch { snapshotFlow { content.appearance }.collectLatest { display(map, it) } }
		}
	}

	override fun onStart(owner: LifecycleOwner) = mapView.onStart()

	override fun onResume(owner: LifecycleOwner) = mapView.onResume()

	override fun onPause(owner: LifecycleOwner) = mapView.onPause()

	override fun onStop(owner: LifecycleOwner) = mapView.onStop()

	suspend fun awaitDisplay() {
		snapshotFlow { isDisplayed }.first { it }
	}

	private suspend fun display(map: MapLibreMap, appearance: MapAppearance) = coroutineScope {
		val style = map.loadStyle(MapStyle.load(context, appearance))
		val canvas = MapCanvas(style, typeface)
		val calls = PathStopsLayer("bt-calls", canvas).also { calls = it }
		val lineStops = PathStopsLayer("bt-line-stops", canvas).also { lineStops = it }
		val stops = StopsLayer(content, canvas, camera)
		val vehicles = VehiclesLayer(content, canvas, camera).also { vehicles = it }
		val paths = PathsLayer(content, canvas, { vehicles.glidingProgress }, { vehicles.showsDots })

		// Les tracés passent sous les noms de rues.
		(paths.lines + paths.journey).forEach { style.addLayerBelow(it, MapStyle.FIRST_LABEL_LAYER) }
		// Du dessous vers le dessus. Les libellés, eux, se départagent dans l'ordre inverse : le dernier passe le premier.
		listOf(
			stops.names, stops.signs, lineStops.dots, lineStops.names,
			vehicles.dots, *paths.journeyAboveDots.toTypedArray(), calls.dots, stops.selectedSign,
			vehicles.glows, vehicles.arrows, vehicles.markers,
			vehicles.names, calls.names, calls.selectedName, lineStops.selectedName, stops.selectedName, vehicles.selectedName,
		).forEach(style::addLayer)
		isDisplayed = true

		launch { calls.runCalls(content) }
		launch { lineStops.runLines(content, camera) { paths.bundle } }
		launch { stops.run() }
		// Avant les tracés, qui attendent de lui où couper celui de la course.
		launch { vehicles.run() }
		launch { paths.run() }
		launch {
			snapshotFlow { content.showsUser }.first { it }
			showUser(map, style)
			@SuppressLint("MissingPermission")
			snapshotFlow { content.isReservedToJourney }.collect { map.locationComponent.isLocationComponentEnabled = !it }
		}
	}

	private suspend fun MapLibreMap.loadStyle(json: String): Style = suspendCancellableCoroutine { continuation ->
		setStyle(Style.Builder().fromJson(json)) { if (continuation.isActive) continuation.resume(it) }
	}

	@SuppressLint("MissingPermission")
	private fun showUser(map: MapLibreMap, style: Style) {
		// Le point garde le bleu du système : aux couleurs de l'app, il passerait pour un véhicule.
		val options = LocationComponentOptions.builder(context)
			.foregroundTintColor(Hue.LOCATION)
			.bearingTintColor(Hue.LOCATION)
			.accuracyColor(Hue.LOCATION)
			.accuracyAlpha(0.12f)
			.trackingGesturesManagement(false)
			.enableStaleState(false)
			.build()
		map.locationComponent.apply {
			activateLocationComponent(
				LocationComponentActivationOptions.builder(context, style).locationComponentOptions(options)
					.useDefaultLocationEngine(true).build(),
			)
			isLocationComponentEnabled = !content.isReservedToJourney
			renderMode = RenderMode.COMPASS
		}
		camera.userShown()
	}

	private fun select(map: MapLibreMap, location: LatLng) {
		val density = context.resources.displayMetrics.density
		val point = map.projection.toScreenLocation(location)

		/** L'élément le plus proche du doigt, s'il est à sa portée. [dy] : où se trouve son dessin, en dp sous sa position. */
		fun <T> nearest(items: Collection<T>, dy: Float, position: (T) -> Coordinate): Pair<T, Double>? = items.map { item ->
			val (latitude, longitude) = position(item)
			val other = map.projection.toScreenLocation(LatLng(latitude, longitude))
			item to hypot(other.x - point.x, other.y + dy * density - point.y).toDouble() / density
		}.filter { it.second < TOUCH_RADIUS }.minByOrNull { it.second }

		val vehicle = nearest(content.vehicles.values, 0f) { it.coordinate }
		val stop = listOfNotNull(
			nearest(displayedStops(content, camera), StopSignImage.plateCenter(1f)) { it.coordinate }
				?.let { (stop, distance) -> Target.Stop(stop.ref, stop.coordinate) to distance },
			nearest(lineStops?.shown.orEmpty(), 0f) { it.coordinate }?.let { (stop, distance) -> Target.Stop(stop.ref, stop.coordinate) to distance },
		).minByOrNull { it.second }
		val call = nearest(calls?.shown.orEmpty(), 0f) { it.coordinate }
		val closest = minOf(vehicle?.second ?: Double.POSITIVE_INFINITY, stop?.second ?: Double.POSITIVE_INFINITY)
		val target = when {
			// Les arrêts de la course affichée passent en premier. Parmi des points, il y a toujours un véhicule plus près du
			// doigt : ils l'emportent alors dès qu'ils sont à portée.
			call != null && (vehicles?.showsDots == true || call.second <= closest + ADVANTAGE) ->
				Target.Call(call.first.ref, call.first.coordinate)
			// À distance comparable, le véhicule l'emporte sur les autres arrêts : il est dessiné par-dessus.
			vehicle != null && vehicle.second <= (stop?.second ?: Double.POSITIVE_INFINITY) + ADVANTAGE ->
				Target.Vehicle(vehicle.first.id, vehicle.first.coordinate)
			else -> stop?.first
		}
		if (target != null) mapView.tick()
		onTap(target)
	}
}
