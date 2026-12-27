package fr.kevinbioj.bustracker.map

import android.graphics.PointF
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import fr.kevinbioj.bustracker.support.Bounds
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.Viewpoint
import fr.kevinbioj.bustracker.support.WorldPoint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.gestures.MoveGestureDetector
import org.maplibre.android.gestures.StandardScaleGestureDetector
import org.maplibre.android.location.OnCameraTrackingChangedListener
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView

/**
 * Seule à déplacer la carte, et une commande à la fois : la suivante met fin à la précédente, qu'elle attende encore
 * sa destination ou qu'elle suive quelque chose. Une commande donnée avant que la carte soit prête s'exécute ensuite.
 */
class MapCamera(
	private val mapView: MapView,
	private val scope: CoroutineScope,
	/** Vue sur laquelle s'ouvre la carte, quoi qu'on lui demande ensuite. */
	private var start: Viewpoint,
	private val coveredHeight: () -> Double,
	/** L'utilisateur prend la carte en main. */
	private val onUserMove: () -> Unit,
	/** L'utilisateur a choisi un autre zoom pour la suite du suivi. */
	private val onFollowedZoom: (Double) -> Unit,
) {
	enum class Target {
		NOTHING, USER, USER_HEADING;

		val isUser: Boolean get() = this == USER || this == USER_HEADING
	}

	/** Vue au repos. */
	data class Viewport(val viewpoint: Viewpoint, val bounds: Bounds) {
		val zoom: Double get() = viewpoint.zoom
	}

	companion object {
		/** Pour montrer un lieu et ses abords. */
		const val PLACE_ZOOM = 15.5
		private const val DURATION = 450

		/** En mètres. Au-delà, la carte saute à destination : l'animation traverserait le pays. */
		private const val LONGEST_ANIMATED_MOVE = 10_000.0
		private const val SETTLE_DELAY = 200L
		private const val SIDE_MARGIN = 40.0
		private const val TOP_MARGIN = 100.0

		/** Moitié basse d'un marqueur et son libellé. */
		private const val MARKER_HEIGHT = 30.0
		private const val CLOSEST_FIT = 15.0
	}

	var target by mutableStateOf(Target.NOTHING)
		private set
	var viewport by mutableStateOf<Viewport?>(null)
		private set
	var heading by mutableStateOf(0.0)
		private set

	/** Hauteur, en dp, des barres posées en bas de la carte sans feuille. Elles ne comptent que pour cadrer plusieurs points. */
	var barsHeight = 0.0

	private val density = mapView.resources.displayMetrics.density
	private val ready = CompletableDeferred<MapLibreMap>()
	private var command: Job? = null
	private var settling: Job? = null
	private var isUserShown by mutableStateOf(false)

	internal fun attach(map: MapLibreMap) {
		map.addOnCameraMoveStartedListener { reason ->
			// Le suivi de l'utilisateur gère lui-même les gestes : un zoom ne l'interrompt pas.
			if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE && follow == null) {
				if (!target.isUser) interrupt()
				onUserMove()
			}
		}
		// Un geste qui interrompt une animation n'est pas annoncé ci-dessus.
		map.addOnMoveListener(object : MapLibreMap.OnMoveListener {
			override fun onMoveBegin(detector: MoveGestureDetector) = onUserMove()
			override fun onMove(detector: MoveGestureDetector) {}
			override fun onMoveEnd(detector: MoveGestureDetector) {}
		})
		map.addOnScaleListener(object : MapLibreMap.OnScaleListener {
			override fun onScaleBegin(detector: StandardScaleGestureDetector) {
				isScaling = true
			}

			override fun onScale(detector: StandardScaleGestureDetector) {
				follow?.zoom = map.cameraPosition.zoom
			}

			override fun onScaleEnd(detector: StandardScaleGestureDetector) {
				isScaling = false
				follow?.let { onFollowedZoom(it.zoom) }
			}
		})
		map.addOnCameraMoveListener { heading = map.cameraPosition.bearing }
		map.addOnCameraIdleListener {
			settling?.cancel()
			settling = scope.launch {
				delay(SETTLE_DELAY)
				settle(map)
			}
		}
		map.locationComponent.addOnCameraTrackingChangedListener(object : OnCameraTrackingChangedListener {
			override fun onCameraTrackingDismissed() {
				if (target.isUser) target = Target.NOTHING
			}

			override fun onCameraTrackingChanged(currentMode: Int) {}
		})
		fun begin() {
			if (ready.isCompleted || mapView.width == 0) return
			map.move(start.center, start.zoom, isAnimated = false)
			ready.complete(map)
		}
		mapView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> begin() }
		begin()
	}

	internal fun userShown() {
		isUserShown = true
	}

	private fun settle(map: MapLibreMap) {
		val center = map.cameraPosition.target ?: return
		val region = map.projection.visibleRegion.latLngBounds
		heading = map.cameraPosition.bearing
		viewport = Viewport(
			Viewpoint(Coordinate(center.latitude, center.longitude), map.cameraPosition.zoom),
			Bounds(region.latitudeSouth, region.longitudeWest, region.latitudeNorth, region.longitudeEast),
		)
	}

	// MARK: Commandes

	private fun run(target: Target = Target.NOTHING, block: suspend (MapLibreMap) -> Unit) {
		val previous = command?.apply { cancel() }
		this.target = target
		command = scope.launch {
			// Un suivi défait en partant ce que le suivant met en place.
			previous?.join()
			val map = ready.await()
			val user = map.locationComponent
			if (!target.isUser && user.isLocationComponentActivated && user.cameraMode != CameraMode.NONE) user.cameraMode = CameraMode.NONE
			block(map)
		}
	}

	fun jumpTo(viewpoint: Viewpoint) {
		if (ready.isCompleted) run { it.move(viewpoint.center, viewpoint.zoom, isAnimated = false) } else start = viewpoint
	}

	fun center(on: Coordinate, zoom: Double) = run { it.move(on, zoom) }

	/** Ne déplace la carte, et n'interrompt ce qu'elle suit, que si le point est caché, ou presque. */
	fun reveal(coordinate: Coordinate) {
		scope.launch {
			val map = ready.await()
			val point = map.projection.toScreenLocation(LatLng(coordinate.latitude, coordinate.longitude))
			val isVisible = point.x / density in SIDE_MARGIN..width - SIDE_MARGIN &&
				point.y / density in TOP_MARGIN..height - coveredHeight() - SIDE_MARGIN
			if (!isVisible) center(coordinate, map.cameraPosition.zoom)
		}
	}

	/** Cadre tous les points dans ce que les barres et la feuille laissent visible. Nord en haut : l'emprise est calculée ainsi. */
	fun fit(coordinates: List<Coordinate>) = run { map ->
		val points = coordinates.map { it.world }
		val (west, east) = points.minOf { it.x } to points.maxOf { it.x }
		val (north, south) = points.minOf { it.y } to points.maxOf { it.y }
		val bottom = max(barsHeight, coveredHeight()) + MARKER_HEIGHT
		val scale = min(
			(width - 2 * SIDE_MARGIN) / max(east - west, 1e-9),
			(height - TOP_MARGIN - bottom).coerceAtLeast(SIDE_MARGIN) / max(south - north, 1e-9),
		)
		map.move(WorldPoint((west + east) / 2, (north + south) / 2).coordinate, log2(scale / 512).coerceIn(2.0, CLOSEST_FIT), bearing = 0.0, top = TOP_MARGIN, bottom = bottom)
	}

	/** Va à une position dès qu'elle est connue. Y renonce si [isWanted] devient faux entre-temps. */
	fun aim(minZoom: Double, isWanted: () -> Boolean, position: () -> Coordinate?) = run { map ->
		val zoom = max(map.cameraPosition.zoom, minZoom)
		snapshotFlow { isWanted() to position() }.takeWhile { it.first }.mapNotNull { it.second }.take(1).collect { map.move(it, zoom) }
	}

	/**
	 * Accompagne une position, et tourne la carte dans le sens de sa marche s'il est connu, tant que [isWanted] est vrai.
	 * La feuille, en changeant de taille, déplace le milieu de ce qui reste visible : la carte s'y recentre aussi.
	 */
	fun follow(zoom: Double, isWanted: () -> Boolean, position: () -> Pair<Coordinate, Double?>?) = run { map ->
		val follow = Follow(map, zoom)
		this.follow = follow
		try {
			snapshotFlow { Triple(isWanted(), position(), coveredHeight()) }.takeWhile { it.first }.mapNotNull { it.second }
				.collect { (coordinate, bearing) ->
					// Une animation ramènerait au zoom d'avant celui que les doigts sont en train de régler.
					if (!follow.isCarried) follow.moveTo(coordinate, bearing, isAnimated = !isScaling)
				}
		} finally {
			this.follow = null
		}
	}

	/** Suivi en cours. [zoom] : celui que les doigts règlent, ou ont réglé. */
	private inner class Follow(private val map: MapLibreMap, var zoom: Double) {
		var isCarried = false

		fun moveTo(coordinate: Coordinate, bearing: Double?, isAnimated: Boolean) =
			map.move(coordinate, zoom, bearing ?: map.cameraPosition.bearing, isAnimated)
	}

	private var follow: Follow? = null
	private var isScaling = false

	/** En suivi, seul reste le zoom, autour du milieu de ce qui est visible : là où se tient le véhicule. */
	internal suspend fun reserve(isReserved: Boolean) {
		val settings = ready.await().uiSettings
		settings.isScrollGesturesEnabled = !isReserved
		settings.isRotateGesturesEnabled = !isReserved
		settings.isDoubleTapGesturesEnabled = !isReserved
		settings.isScaleVelocityAnimationEnabled = !isReserved
		if (!isReserved) settings.focalPoint = null
		else snapshotFlow(coveredHeight).collect { settings.focalPoint = PointF((width / 2 * density).toFloat(), ((height - it) / 2 * density).toFloat()) }
	}

	/** Un véhicule glisse, et emmène la carte image par image : rien d'autre ne doit l'animer. */
	internal val isCarried: Boolean get() = follow?.isCarried == true

	internal fun carry(coordinate: Coordinate, bearing: Double?, isLast: Boolean) {
		val follow = follow ?: return
		follow.isCarried = !isLast
		follow.moveTo(coordinate, bearing, isAnimated = false)
	}

	private fun interrupt() = run { }

	fun trackUser() = track(Target.USER)

	fun cycleTracking() = track(if (target == Target.USER) Target.USER_HEADING else Target.USER)

	private fun track(target: Target) = run(target) { map ->
		snapshotFlow { isUserShown }.first { it }
		val turns = target == Target.USER_HEADING
		val zoom = max(map.cameraPosition.zoom, PLACE_ZOOM)
		// Le suivi anime toujours son départ : on l'amène d'abord sur place.
		map.locationComponent.lastKnownLocation?.let { Coordinate(it.latitude, it.longitude) }?.takeUnless { map.isNear(it) }
			?.let { map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(it.latitude, it.longitude), zoom)) }
		map.locationComponent.setCameraMode(
			if (turns) CameraMode.TRACKING_COMPASS else CameraMode.TRACKING, DURATION.toLong(), zoom,
			if (turns) null else 0.0, null, null,
		)
	}

	fun resetNorth() {
		if (target == Target.USER_HEADING) trackUser()
		else scope.launch { ready.await().easeCamera(CameraUpdateFactory.bearingTo(0.0), DURATION) }
	}

	// MARK: Géométrie

	private val width: Double get() = (mapView.width / density).toDouble()
	private val height: Double get() = (mapView.height / density).toDouble()

	/** Côté du monde en dp. */
	internal val worldSize: Double get() = worldSize(viewport?.zoom ?: 0.0)

	private fun worldSize(zoom: Double) = 512 * 2.0.pow(zoom)

	/** Décalage vers le bas, en dp, entre le centre de la carte et celui de ce que la feuille laisse visible. */
	val centerShift: Double get() = -coveredHeight() / 2

	/** Centre de ce que la feuille laisse visible, une fois la carte affichée. */
	suspend fun visibleCenter(): Coordinate {
		val (center, zoom) = snapshotFlow { viewport }.filterNotNull().first().viewpoint
		return center.shifted(centerShift, zoom, heading)
	}

	/** Point situé [down] dp plus bas à l'écran, la carte pouvant être tournée. */
	private fun Coordinate.shifted(down: Double, zoom: Double, heading: Double): Coordinate {
		val angle = heading * PI / 180
		val distance = down / worldSize(zoom)
		return WorldPoint(world.x - distance * sin(angle), world.y + distance * cos(angle)).coordinate
	}

	private fun MapLibreMap.isNear(coordinate: Coordinate): Boolean {
		val center = cameraPosition.target ?: return false
		return Coordinate(center.latitude, center.longitude).metersTo(coordinate) <= LONGEST_ANIMATED_MOVE
	}

	/** Place [on] au milieu de ce que [top] et [bottom] laissent visible. */
	private fun MapLibreMap.move(
		on: Coordinate, zoom: Double, bearing: Double = cameraPosition.bearing, isAnimated: Boolean = true,
		top: Double = 0.0, bottom: Double = coveredHeight(),
	) {
		val center = on.shifted((bottom - top) / 2, zoom, bearing)
		val update = CameraUpdateFactory.newCameraPosition(
			CameraPosition.Builder(cameraPosition).target(LatLng(center.latitude, center.longitude)).zoom(zoom).bearing(bearing).build(),
		)
		if (isAnimated && isNear(center)) easeCamera(update, DURATION, true) else moveCamera(update)
	}
}
