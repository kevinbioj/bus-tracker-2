package fr.kevinbioj.bustracker.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.stops.Departure
import fr.kevinbioj.bustracker.ui.Detent
import fr.kevinbioj.bustracker.ui.SheetState
import fr.kevinbioj.bustracker.ui.Symbols

/** Écrans empilables, aussi bien dans un onglet que dans la feuille posée sur la carte. */
sealed interface Route {
	/** Se voit aussi sur la carte, à côté de sa fiche. */
	val isOnMap: Boolean get() = this is Journey || this is Stop || this is ScheduledJourney

	data object Map : Route
	data object Data : Route
	data object Settings : Route
	data object Search : Route
	data class Journey(val id: String) : Route
	data class Stop(val ref: String) : Route
	data object Nearby : Route
	data object LiveLines : Route
	data class Region(val id: Int) : Route
	data class Network(val id: Int) : Route
	data class Line(val id: Int) : Route
	data class Vehicle(val id: Int) : Route
	data class JourneyActivity(val id: Int) : Route
	/** Course que personne ne suit, annoncée par [departure] à la station ou au quai [stopRef]. */
	data class ScheduledJourney(val stopRef: String, val departure: Departure) : Route
	data object Announcements : Route
	data object About : Route
	data object Countries : Route
}

enum class AppTab(val title: String, val symbol: ImageVector, val root: Route) {
	MAP("Carte", Symbols.map, Route.Map),
	DATA("Données", Symbols.data, Route.Data),
	SETTINGS("Réglages", Symbols.settings, Route.Settings),
	SEARCH("Recherche", Symbols.search, Route.Search),
}

/** Où l'on se trouve : l'onglet, sa pile d'écrans, et la feuille de la carte. */
class Navigator {
	var tab by mutableStateOf(AppTab.MAP)
	private val stacks = mutableStateMapOf<AppTab, List<Route>>()

	/** Écrans empilés dans la feuille de la carte, du plus ancien au plus récent ; aucun, elle est fermée. */
	var sheet by mutableStateOf(emptyList<Route>())
		private set
	val sheetState = SheetState(Detent.entries)
	var isPickingFilter by mutableStateOf(false)

	// MARK: Onglets

	/** Écrans d'un onglet, sa racine comprise. */
	fun stack(tab: AppTab): List<Route> = stacks[tab] ?: listOf(tab.root)

	fun open(tab: AppTab, vararg routes: Route) {
		stacks[tab] = listOf(tab.root) + routes
		this.tab = tab
	}

	fun push(tab: AppTab, route: Route) {
		stacks[tab] = stack(tab) + route
	}

	fun pop(tab: AppTab) {
		stacks[tab] = stack(tab).dropLast(1).ifEmpty { listOf(tab.root) }
	}

	// MARK: Feuille

	/** [zoom] visé, et non celui de l'instant : une mise à jour peut tomber en pleine animation. */
	data class Following(val journeyId: String, val zoom: Double)

	/** Course que la carte suit. Elle le reste sous un arrêt empilé par-dessus sa fiche. */
	var following by mutableStateOf<Following?>(null)
	val isFollowing: Boolean get() = following != null && following?.journeyId == activeJourneyId

	/** Le véhicule reste tracé pendant qu'on consulte un arrêt empilé par-dessus sa fiche. */
	val activeJourneyId: String? get() = sheet.filterIsInstance<Route.Journey>().lastOrNull()?.id
	val activeStopRef: String? get() = sheet.filterIsInstance<Route.Stop>().lastOrNull()?.ref

	/** Place que la feuille prend au bas de la carte. En grand, elle la cache toute : c'est la mi-hauteur qui compte. */
	val coveredHeight: Dp
		get() = if (sheet.isEmpty()) 0.dp else minOf(sheetState.heightOf(sheetState.detent), sheetState.heightOf(Detent.MEDIUM))

	/** Remplace ce que montrait la feuille. Déjà ouverte, elle garde sa hauteur. */
	fun openSheet(route: Route) {
		if (sheet.isEmpty()) sheetState.detent = if (route is Route.Journey) Detent.COMPACT else Detent.MEDIUM
		sheet = listOf(route)
		following = null
	}

	/** Ce qui se voit sur la carte lui laisse la moitié de l'écran ; le reste se lit en grand. */
	fun pushSheet(route: Route) {
		sheetState.detent = if (route.isOnMap) Detent.MEDIUM else Detent.LARGE
		sheet = sheet + route
	}

	fun popSheet() {
		sheet = sheet.dropLast(1)
	}

	fun closeSheet() {
		sheet = emptyList()
		following = null
	}
}
