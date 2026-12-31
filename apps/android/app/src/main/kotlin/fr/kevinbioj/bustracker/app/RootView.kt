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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import fr.kevinbioj.bustracker.catalog.LocalCatalog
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
import fr.kevinbioj.bustracker.settings.LocalSettings
import fr.kevinbioj.bustracker.settings.OnboardingView
import fr.kevinbioj.bustracker.settings.SettingsView
import fr.kevinbioj.bustracker.stops.NearbyView
import fr.kevinbioj.bustracker.stops.StopView
import fr.kevinbioj.bustracker.ui.LocalBottomBarHeight
import fr.kevinbioj.bustracker.ui.LocalIsActive
import fr.kevinbioj.bustracker.ui.ModalSheet
import fr.kevinbioj.bustracker.ui.Sheet
import fr.kevinbioj.bustracker.ui.StackHost
import fr.kevinbioj.bustracker.ui.scheme

@Composable
fun RootView(model: AppModel) {
	val isDark = isSystemInDarkTheme()
	SideEffect { model.isSystemDark = isDark }
	CompositionLocalProvider(LocalModel provides model, LocalCatalog provides model.catalog, LocalSettings provides model.settings) { Content(model) }
}

@Composable
private fun Content(model: AppModel) {
	val navigator = model.navigator
	val focus = LocalFocusManager.current
	val visited = remember { mutableStateSetOf(AppTab.MAP) }
	LaunchedEffect(navigator.tab) {
		visited += navigator.tab
		// Un champ de l'onglet quitté rappellerait sinon le clavier.
		focus.clearFocus()
	}

	BackHandler(navigator.tab != AppTab.MAP) { navigator.tab = AppTab.MAP }

	Box(Modifier.fillMaxSize().background(scheme.surface)) {
		Box(Modifier.fillMaxSize()) {
			for (tab in AppTab.entries) {
				val isSelected = tab == navigator.tab
				if (tab !in visited && !isSelected) continue
				key(tab) {
					Box(
						Modifier.fillMaxSize().zIndex(if (isSelected) 1f else 0f).drawWithContent { if (isSelected) drawContent() },
					) {
						CompositionLocalProvider(
							LocalIsActive provides isSelected,
							LocalBottomBarHeight provides tabBarHeight(hasAccessory = model.filter != null),
							LocalNavigate provides { navigator.push(tab, it) },
						) { StackHost(navigator.stack(tab), onBack = { navigator.pop(tab) }) { TabScreen(it) } }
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
		) { TabBar() }

		Sheet(navigator.sheet.takeIf { isSheetOpen }, navigator.sheetState, onDismiss = navigator::closeSheet) { routes ->
			key(routes.first()) { StackHost(routes, onBack = model::popSheet) { SheetScreen(it) } }
		}
	}

	ModalSheet(model.isOnboarding, model::finishOnboarding, isTall = true) { OnboardingView() }
}

@Composable
private fun TabScreen(route: TabRoute) {
	when (route) {
		TabRoute.Map -> MapScreen()
		TabRoute.Data -> NetworksView()
		TabRoute.Settings -> SettingsView()
		TabRoute.Search -> SearchView()
		is TabRoute.Region -> RegionView(route.id)
		is TabRoute.Network -> NetworkView(route.id)
		is TabRoute.Line -> LineView(route.id)
		is TabRoute.Vehicle -> VehicleView(route.id)
		is TabRoute.JourneyActivity -> JourneyActivityView(route.id)
		TabRoute.Announcements -> AnnouncementsView()
		TabRoute.About -> AboutView()
		TabRoute.Countries -> CountriesView()
	}
}

@Composable
private fun SheetScreen(route: SheetRoute) {
	when (route) {
		is SheetRoute.Journey -> JourneyView(route.id)
		is SheetRoute.Stop -> StopView(route.ref)
		SheetRoute.Nearby -> NearbyView()
		SheetRoute.LiveLines -> LiveLinesView()
		is SheetRoute.ScheduledJourney -> ScheduledJourneyView(route.stopRef, route.departure)
	}
}
