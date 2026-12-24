package fr.kevinbioj.bustracker.map

import android.content.Context
import android.graphics.Bitmap
import fr.kevinbioj.bustracker.support.Coordinate
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.Style
import org.maplibre.android.snapshotter.MapSnapshotter

/** Image fixe des environs d'un point, aux dimensions données en dp ; nulle si la carte n'a pu être chargée. */
suspend fun mapPreview(context: Context, center: Coordinate, width: Int, height: Int, isDark: Boolean): Bitmap? =
	suspendCancellableCoroutine { continuation ->
		val options = MapSnapshotter.Options(width, height)
			.withPixelRatio(context.resources.displayMetrics.density)
			.withLogo(false)
			.withCameraPosition(CameraPosition.Builder().target(LatLng(center.latitude, center.longitude)).zoom(13.5).build())
			.withStyleBuilder(Style.Builder().fromJson(MapStyle.load(context, if (isDark) MapAppearance.DARK else MapAppearance.LIGHT)))
		val snapshotter = MapSnapshotter(context, options)
		continuation.invokeOnCancellation { snapshotter.cancel() }
		snapshotter.start({ if (continuation.isActive) continuation.resume(it.bitmap) }, { if (continuation.isActive) continuation.resume(null) })
	}
