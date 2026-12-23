package fr.kevinbioj.bustracker.views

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.data.RealtimeClient
import fr.kevinbioj.bustracker.map.MapAppearance
import fr.kevinbioj.bustracker.map.MapCamera
import fr.kevinbioj.bustracker.ui.Backdrop
import fr.kevinbioj.bustracker.ui.Detent
import fr.kevinbioj.bustracker.ui.LocalBottomBarHeight
import fr.kevinbioj.bustracker.ui.ModalSheet
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.backdropSource
import fr.kevinbioj.bustracker.ui.blurFade
import fr.kevinbioj.bustracker.ui.browse
import fr.kevinbioj.bustracker.ui.glass
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.rememberBackdrop
import fr.kevinbioj.bustracker.ui.semibold
import fr.kevinbioj.bustracker.ui.tappable
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun MapScreen() {
	val model = LocalModel.current
	val backdrop = rememberBackdrop()
	val barsHeight = LocalBottomBarHeight.current
	SideEffect { model.map.camera.barsHeight = barsHeight.value.toDouble() }
	var showsDisplayOptions by remember { mutableStateOf(false) }

	Box(Modifier.fillMaxSize()) {
		AndroidView(
			factory = { model.map.mapView.also { (it.parent as? ViewGroup)?.removeView(it) } },
			modifier = Modifier.fillMaxSize().backdropSource(backdrop),
		)
		MapCenterMark(Modifier.align(Alignment.Center))
		// La barre d'état reste lisible sur la carte.
		val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
		Box(Modifier.fillMaxWidth().height(statusBar + 16.dp).blurFade(backdrop, palette.background.copy(alpha = 0.35f), solid = 0.4f))
		ConnectionBanner(backdrop, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 6.dp))
		Compass(backdrop, Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 8.dp, end = 14.dp))
		Attribution(Modifier.align(Alignment.BottomStart).padding(start = 14.dp, bottom = controlsInset() - 6.dp))
		Controls(backdrop, Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = controlsInset())) { showsDisplayOptions = true }
	}

	if (showsDisplayOptions) ModalSheet({ showsDisplayOptions = false }) { DisplayOptionsView() }
	if (model.navigator.isPickingFilter) {
		ModalSheet({ model.navigator.isPickingFilter = false }, detents = listOf(Detent.LARGE)) { FilterPicker() }
	}
}

/** Repère de la version web : l'endroit d'où partent les départs à proximité. */
@Composable
private fun MapCenterMark(modifier: Modifier) {
	val model = LocalModel.current
	val covered by animateDpAsState(model.navigator.coveredHeight, label = "center")
	val color = if (model.content.appearance.isDark) Color(0xCCD4D4D4) else Color(0xCC737373)
	AnimatedVisibility(model.isNearbyAroundMap, modifier.offset(y = -covered / 2), enter = fadeIn(), exit = fadeOut()) {
		Box(Modifier.size(6.dp).background(color, CircleShape))
	}
}

/** Au-dessus de la barre d'onglets, ou de la feuille repliée. */
@Composable
private fun controlsInset(): Dp {
	val navigator = LocalModel.current.navigator
	val occupied = if (navigator.sheet.isEmpty()) LocalBottomBarHeight.current else navigator.sheetState.heightOf(Detent.COMPACT)
	return animateDpAsState(occupied + 14.dp, label = "controls").value
}

/** À portée du pouce, au-dessus de la barre d'onglets ou de la feuille repliée. */
@Composable
private fun Controls(backdrop: Backdrop, modifier: Modifier, openDisplayOptions: () -> Unit) {
	val model = LocalModel.current
	val navigator = model.navigator
	val isVisible = navigator.sheet.isEmpty() || navigator.sheetState.detent == Detent.COMPACT
	val opacity by animateFloatAsState(if (isVisible) 1f else 0f, label = "controls")
	if (opacity == 0f) return
	Column(modifier.alpha(opacity), Arrangement.spacedBy(10.dp)) {
		MapButton("Affichage", Symbols.layers, backdrop, onClick = openDisplayOptions)
		MapButton("Filtrer", Symbols.filter, backdrop) { navigator.isPickingFilter = true }
		MapButton("Départs à proximité", Symbols.signpost, backdrop) { navigator.openSheet(Route.Nearby, Detent.MEDIUM) }
		val camera = model.map.camera
		val symbol = when (camera.target) {
			MapCamera.Target.USER -> Symbols.locationFilled
			MapCamera.Target.USER_HEADING -> Symbols.heading
			MapCamera.Target.NOTHING, MapCamera.Target.VEHICLE -> Symbols.location
		}
		MapButton("Ma position", symbol, backdrop, ticks = true) {
			when {
				model.isNearbyAroundMap -> model.searchNearby()
				camera.target.isUser -> camera.cycleTracking()
				else -> model.scope.launch { model.locate() }
			}
		}
	}
}

@Composable
private fun MapButton(title: String, symbol: ImageVector, backdrop: Backdrop, ticks: Boolean = false, onClick: () -> Unit) {
	Box(
		Modifier.size(46.dp).glass(CircleShape, backdrop).tappable(ticks = ticks, onClick = onClick).semantics { contentDescription = title },
		Alignment.Center,
	) { AnimatedContent(symbol, label = title) { Symbol(it, 24.dp) } }
}

/** N'apparaît que si la carte est tournée ; la toucher remet le nord en haut. */
@Composable
private fun Compass(backdrop: Backdrop, modifier: Modifier) {
	val camera = LocalModel.current.map.camera
	val isTurned = abs(((camera.heading + 180) % 360) - 180) > 1
	AnimatedVisibility(isTurned, modifier, enter = fadeIn(), exit = fadeOut()) {
		Box(
			Modifier.size(42.dp).glass(CircleShape, backdrop).tappable(onClick = camera::resetNorth)
				.semantics { contentDescription = "Remettre le nord en haut" },
			Alignment.Center,
		) {
			Column(Modifier.rotate(-camera.heading.toFloat()), horizontalAlignment = Alignment.CenterHorizontally) {
				Box(Modifier.size(4.dp, 9.dp).background(Color(0xFFFF3B30), CircleShape))
				Text("N", style = Type.footnote.semibold)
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
		style = Type.caption2,
	)
}

/** Ne se montre que si la connexion tarde : une reconnexion rapide n'intéresse personne. */
@Composable
private fun ConnectionBanner(backdrop: Backdrop, modifier: Modifier) {
	val status = LocalModel.current.realtime.status
	var isVisible by remember { mutableStateOf(false) }
	LaunchedEffect(status) {
		if (status != RealtimeClient.Status.OPEN) delay(3000)
		isVisible = status != RealtimeClient.Status.OPEN
	}
	AnimatedVisibility(isVisible, modifier, enter = fadeIn(), exit = fadeOut()) {
		Row(
			Modifier.glass(CircleShape, backdrop).padding(horizontal = 14.dp, vertical = 8.dp),
			Arrangement.spacedBy(6.dp),
			Alignment.CenterVertically,
		) {
			Symbol(Symbols.offline, 17.dp)
			Text(if (status == RealtimeClient.Status.INCOMPATIBLE) "Mettez l'app à jour" else "Reconnexion…", style = Type.footnote.semibold)
		}
	}
}
