package fr.kevinbioj.bustracker.app

import android.view.ViewGroup
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.filter.FilterPicker
import fr.kevinbioj.bustracker.map.MapAppearance
import fr.kevinbioj.bustracker.map.MapCamera
import fr.kevinbioj.bustracker.realtime.RealtimeClient
import fr.kevinbioj.bustracker.settings.DisplayOptionsView
import fr.kevinbioj.bustracker.support.Hue
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.support.tick
import fr.kevinbioj.bustracker.ui.Detent
import fr.kevinbioj.bustracker.ui.LocalBottomBarHeight
import fr.kevinbioj.bustracker.ui.ModalSheet
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.browse
import fr.kevinbioj.bustracker.ui.scheme
import fr.kevinbioj.bustracker.ui.semibold
import fr.kevinbioj.bustracker.ui.tappable
import kotlin.math.abs
import kotlinx.coroutines.delay

@Composable
fun MapScreen() {
	val model = LocalModel.current
	val barsHeight = LocalBottomBarHeight.current
	SideEffect { model.map.camera.barsHeight = barsHeight.value.toDouble() }
	var showsDisplayOptions by remember { mutableStateOf(false) }

	Box(Modifier.fillMaxSize()) {
		AndroidView(
			factory = { model.map.mapView.also { (it.parent as? ViewGroup)?.removeView(it) } },
			modifier = Modifier.fillMaxSize(),
		)
		MapCenterMark(Modifier.align(Alignment.Center))
		// La barre d'état reste lisible sur la carte.
		val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
		Box(
			Modifier.fillMaxWidth().height(statusBar + 16.dp)
				.background(Brush.verticalGradient(listOf(scheme.surface.copy(alpha = 0.8f), scheme.surface.copy(alpha = 0f)))),
		)
		ConnectionBanner(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 6.dp))
		Compass(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 8.dp, end = 16.dp))
		Attribution(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = controlsInset() - 6.dp))
		Controls(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = controlsInset())) { showsDisplayOptions = true }
	}

	ModalSheet(showsDisplayOptions, { showsDisplayOptions = false }) { DisplayOptionsView() }
	ModalSheet(model.navigator.isPickingFilter, { model.navigator.isPickingFilter = false }, isTall = true) { FilterPicker() }
}

/** Repère de la version web : l'endroit d'où partent les départs à proximité. */
@Composable
private fun MapCenterMark(modifier: Modifier) {
	val model = LocalModel.current
	val shift by animateDpAsState(model.map.camera.centerShift.dp, label = "center")
	val color = if (model.content.appearance.isDark) Color(0xCCD4D4D4) else Color(0xCC737373)
	AnimatedVisibility(model.nearby.isAroundMap, modifier.offset(y = shift), enter = fadeIn(), exit = fadeOut()) {
		Box(Modifier.size(6.dp).background(color, CircleShape))
	}
}

@Composable
private fun controlsInset(): Dp {
	val navigator = LocalModel.current.navigator
	val occupied = if (navigator.sheet.isEmpty()) LocalBottomBarHeight.current else navigator.sheetState.heightOf(Detent.COMPACT)
	return animateDpAsState(occupied + 16.dp, label = "controls").value
}

@Composable
private fun Controls(modifier: Modifier, openDisplayOptions: () -> Unit) {
	val model = LocalModel.current
	val navigator = model.navigator
	val isVisible = navigator.sheet.isEmpty() || navigator.sheetState.detent == Detent.COMPACT && !navigator.isFollowing
	val opacity by animateFloatAsState(if (isVisible) 1f else 0f, label = "controls")
	if (opacity == 0f) return
	Column(modifier.alpha(opacity), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
		MapButton(string(R.string.display), Symbols.layers) { openDisplayOptions() }
		MapButton(string(R.string.filter), Symbols.filter) { navigator.isPickingFilter = true }
		MapButton(string(R.string.nearby_departures), Symbols.nearby) { model.openSheet(Route.Nearby) }
		val symbol = when (model.map.camera.target) {
			MapCamera.Target.USER -> Symbols.locationFilled
			MapCamera.Target.USER_HEADING -> Symbols.heading
			MapCamera.Target.NOTHING -> Symbols.location
		}
		val view = LocalView.current
		FloatingActionButton(
			onClick = {
				view.tick()
				model.locate()
			},
			modifier = Modifier.padding(top = 8.dp),
		) { AnimatedContent(symbol, label = "locate") { Symbol(it, 24.dp, description = string(R.string.my_location)) } }
	}
}

@Composable
private fun MapButton(title: String, symbol: ImageVector, onClick: () -> Unit) =
	SmallFloatingActionButton(onClick, containerColor = scheme.surfaceContainerHigh, contentColor = scheme.onSurfaceVariant) {
		Symbol(symbol, 24.dp, description = title)
	}

/** En suivi, elle ne se touche pas : c'est le véhicule qui oriente la carte. */
@Composable
private fun Compass(modifier: Modifier) {
	val model = LocalModel.current
	val camera = model.map.camera
	val isTurned = abs(((camera.heading + 180) % 360) - 180) > 1
	AnimatedVisibility(isTurned, modifier, enter = fadeIn(), exit = fadeOut()) {
		Surface(
			onClick = camera::resetNorth,
			modifier = Modifier.size(40.dp).semantics { contentDescription = string(R.string.point_north_up) },
			enabled = !model.navigator.isFollowing,
			shape = CircleShape,
			color = scheme.surfaceContainerHigh,
			shadowElevation = 3.dp,
		) {
			Column(Modifier.rotate(-camera.heading.toFloat()), Arrangement.Center, Alignment.CenterHorizontally) {
				Box(Modifier.size(4.dp, 9.dp).background(Color(Hue.BRIGHT_RED), CircleShape))
				Text("N", style = Type.labelLarge.semibold)
			}
		}
	}
}

/** Mention due aux auteurs des données de la carte. */
@Composable
private fun Attribution(modifier: Modifier) {
	val model = LocalModel.current
	val context = LocalContext.current
	val appearance = model.content.appearance
	Text(
		if (appearance == MapAppearance.SATELLITE) "© IGN · OpenStreetMap" else "© OpenStreetMap · OpenMapTiles",
		modifier.tappable { context.browse("https://www.openstreetmap.org/copyright") },
		color = if (appearance.isDark) Color(0xCCFFFFFF) else Color(0x99000000),
		style = Type.labelSmall,
	)
}

/** Ne se montre que si la connexion tarde : une reconnexion rapide n'intéresse personne. */
@Composable
private fun ConnectionBanner(modifier: Modifier) {
	val status = LocalModel.current.realtime.status
	var isVisible by remember { mutableStateOf(false) }
	LaunchedEffect(status) {
		if (status != RealtimeClient.Status.OPEN) delay(3000)
		isVisible = status != RealtimeClient.Status.OPEN
	}
	AnimatedVisibility(isVisible, modifier, enter = fadeIn(), exit = fadeOut()) {
		Surface(shape = MaterialTheme.shapes.small, color = scheme.inverseSurface, shadowElevation = 3.dp) {
			Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
				Symbol(Symbols.disconnected, 18.dp)
				Text(if (status == RealtimeClient.Status.INCOMPATIBLE) string(R.string.update_the_app) else string(R.string.reconnecting), style = Type.bodyMedium)
			}
		}
	}
}
