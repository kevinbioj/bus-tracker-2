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
import fr.kevinbioj.bustracker.settings.OnboardingView
import fr.kevinbioj.bustracker.settings.SettingsView
import fr.kevinbioj.bustracker.stops.NearbyView
import fr.kevinbioj.bustracker.stops.StopView
import fr.kevinbioj.bustracker.ui.LocalBottomBarHeight
import fr.kevinbioj.bustracker.ui.LocalImages
import fr.kevinbioj.bustracker.ui.LocalIsActive
import fr.kevinbioj.bustracker.ui.ModalSheet
import fr.kevinbioj.bustracker.ui.Sheet
import fr.kevinbioj.bustracker.ui.StackHost
import fr.kevinbioj.bustracker.ui.scheme

@Composable
fun RootView(model: AppModel) {
	val isDark = isSystemInDarkTheme()
	SideEffect { model.isSystemDark = isDark }
	CompositionLocalProvider(LocalModel provides model, LocalImages provides model.images) { Content(model) }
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

	// Retour au bas d'une pile : à la carte d'abord, puis hors de l'app.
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
		) { TabBar() }

		Sheet(navigator.sheet.takeIf { isSheetOpen }, navigator.sheetState, onDismiss = navigator::closeSheet) { routes ->
			CompositionLocalProvider(LocalNavigate provides model::push) {
				// Remplacer la racine ouvre une autre fiche, sans rien garder de la précédente.
				key(routes.first()) { StackHost(routes, onBack = model::popSheet) { RouteView(it) } }
			}
		}
	}

	ModalSheet(model.isOnboarding, model::finishOnboarding, isTall = true) { OnboardingView() }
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
