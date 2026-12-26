package fr.kevinbioj.bustracker.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import fr.kevinbioj.bustracker.filter.LiveLinesView
import fr.kevinbioj.bustracker.fleet.JourneyActivityView
import fr.kevinbioj.bustracker.fleet.LineView
import fr.kevinbioj.bustracker.fleet.NetworkView
import fr.kevinbioj.bustracker.fleet.NetworksView
import fr.kevinbioj.bustracker.fleet.RegionView
import fr.kevinbioj.bustracker.fleet.VehicleView
import fr.kevinbioj.bustracker.journeys.JourneyView
import fr.kevinbioj.bustracker.journeys.ScheduledJourneyView
import fr.kevinbioj.bustracker.search.SearchView
import fr.kevinbioj.bustracker.settings.AboutView
import fr.kevinbioj.bustracker.settings.AnnouncementsView
import fr.kevinbioj.bustracker.settings.CountriesView
import fr.kevinbioj.bustracker.settings.SettingsView
import fr.kevinbioj.bustracker.stops.NearbyView
import fr.kevinbioj.bustracker.stops.StopView
import fr.kevinbioj.bustracker.ui.LocalBottomBarHeight
import fr.kevinbioj.bustracker.ui.LocalFrameTicker
import fr.kevinbioj.bustracker.ui.LocalImages
import fr.kevinbioj.bustracker.ui.LocalIsActive
import fr.kevinbioj.bustracker.ui.LocalSheetRegistry
import fr.kevinbioj.bustracker.ui.Sheet
import fr.kevinbioj.bustracker.ui.SheetHost
import fr.kevinbioj.bustracker.ui.SheetRegistry
import fr.kevinbioj.bustracker.ui.StackHost
import fr.kevinbioj.bustracker.ui.backdropSource
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.rememberBackdrop
import fr.kevinbioj.bustracker.ui.rememberFrameTicker

@Composable
fun RootView(model: AppModel) {
	val registry = remember { SheetRegistry() }
	val isDark = isSystemInDarkTheme()
	SideEffect { model.isSystemDark = isDark }
	CompositionLocalProvider(
		LocalModel provides model, LocalImages provides model.images, LocalSheetRegistry provides registry, LocalFrameTicker provides rememberFrameTicker(),
	) { Content(model, registry) }
}

@Composable
private fun Content(model: AppModel, registry: SheetRegistry) {
	val navigator = model.navigator
	val backdrop = rememberBackdrop()
	val focus = LocalFocusManager.current
	// Un onglet se compose à sa première visite, puis garde son état.
	val visited = remember { mutableStateSetOf(AppTab.MAP) }
	var isMinimized by remember { mutableStateOf(false) }
	LaunchedEffect(navigator.tab) {
		visited += navigator.tab
		isMinimized = false
		// Un champ de l'onglet quitté rappellerait sinon le clavier.
		focus.clearFocus()
	}
	val minimizeOnScroll = remember {
		object : NestedScrollConnection {
			override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
				if (consumed.y < -2) isMinimized = true else if (consumed.y > 2 || available.y > 0) isMinimized = false
				return Offset.Zero
			}
		}
	}

	// Retour au bas d'une pile : à la carte d'abord, puis hors de l'app.
	BackHandler(navigator.tab != AppTab.MAP) { navigator.tab = AppTab.MAP }

	Box(Modifier.fillMaxSize().background(palette.background)) {
		Box(Modifier.fillMaxSize().backdropSource(backdrop)) {
			for (tab in AppTab.entries) {
				val isSelected = tab == navigator.tab
				if (tab !in visited && !isSelected) continue
				key(tab) {
					Box(
						Modifier.fillMaxSize().zIndex(if (isSelected) 1f else 0f).drawWithContent { if (isSelected) drawContent() }
							// L'élan d'une liste qu'on vient de quitter ne compte plus.
							.then(if (isSelected) Modifier.nestedScroll(minimizeOnScroll) else Modifier),
					) {
						CompositionLocalProvider(
							LocalIsActive provides isSelected,
							LocalBottomBarHeight provides tabBarHeight(hasAccessory = model.filter != null),
							LocalNavigate provides { navigator.push(tab, it) },
						) { StackHost(navigator.stack(tab), onBack = { navigator.pop(tab) }) { RouteView(it) } }
					}
				}
			}
		}

		val isKeyboardOpen = WindowInsets.ime.asPaddingValues().calculateBottomPadding() > 0.dp
		val isSheetOpen = navigator.tab == AppTab.MAP && navigator.sheet.isNotEmpty()
		AnimatedVisibility(
			visible = !isSheetOpen && !isKeyboardOpen,
			modifier = Modifier.align(Alignment.BottomCenter),
			enter = fadeIn() + slideInVertically { it / 2 },
			exit = fadeOut() + slideOutVertically { it / 2 },
		) { TabBar(backdrop, isMinimized) { isMinimized = false } }

		Sheet(
			navigator.sheet.takeIf { isSheetOpen }, navigator.sheetState, isModal = false, backdrop, onDismiss = navigator::closeSheet,
		) { routes ->
			CompositionLocalProvider(LocalNavigate provides model::push) {
				// Remplacer la racine ouvre une autre fiche, sans rien garder de la précédente.
				key(routes.first()) { StackHost(routes, onBack = model::popSheet) { RouteView(it) } }
			}
		}
		SheetHost(registry, backdrop)
	}
}

@Composable
private fun RouteView(route: Route) {
	when (route) {
		Route.Map -> MapScreen()
		Route.Data -> NetworksView()
		Route.Settings -> SettingsView()
		Route.Search -> SearchView()
		is Route.Journey -> JourneyView(route.id)
		is Route.Stop -> StopView(route.ref)
		Route.Nearby -> NearbyView()
		Route.LiveLines -> LiveLinesView()
		is Route.Region -> RegionView(route.id)
		is Route.Network -> NetworkView(route.id)
		is Route.Line -> LineView(route.id)
		is Route.Vehicle -> VehicleView(route.id)
		is Route.JourneyActivity -> JourneyActivityView(route.id)
		is Route.ScheduledJourney -> ScheduledJourneyView(route.stopRef, route.departure)
		Route.Announcements -> AnnouncementsView()
		Route.About -> AboutView()
		Route.Countries -> CountriesView()
	}
}
