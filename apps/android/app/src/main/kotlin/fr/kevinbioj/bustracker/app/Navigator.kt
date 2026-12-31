package fr.kevinbioj.bustracker.app

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.stops.Departure
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.Detent
import fr.kevinbioj.bustracker.ui.SheetState
import fr.kevinbioj.bustracker.ui.Symbols

sealed interface TabRoute {
	data object Map : TabRoute
	data object Data : TabRoute
	data object Settings : TabRoute
	data object Search : TabRoute
	data class Region(val id: Int) : TabRoute
	data class Network(val id: Int) : TabRoute
	data class Line(val id: Int) : TabRoute
	data class Vehicle(val id: Int) : TabRoute
	data class JourneyActivity(val id: Int) : TabRoute
	data object Announcements : TabRoute
	data object About : TabRoute
	data object Countries : TabRoute
}

sealed interface SheetRoute {
	data class Journey(val id: String) : SheetRoute
	data class Stop(val ref: String) : SheetRoute
	data object Nearby : SheetRoute
	data object LiveLines : SheetRoute

	/** Course que personne ne suit, annoncée par [departure] à la station ou au quai [stopRef]. */
	data class ScheduledJourney(val stopRef: String, val departure: Departure) : SheetRoute
}

enum class AppTab(@StringRes private val titleId: Int, val symbol: ImageVector, val outline: ImageVector, val root: TabRoute) {
	MAP(R.string.map, Symbols.map, Symbols.mapOutline, TabRoute.Map),
	DATA(R.string.data, Symbols.data, Symbols.dataOutline, TabRoute.Data),
	SETTINGS(R.string.settings, Symbols.settings, Symbols.settingsOutline, TabRoute.Settings),
	SEARCH(R.string.search_title, Symbols.search, Symbols.search, TabRoute.Search),
	;

	val title: String get() = string(titleId)
}

class Navigator {
	var tab by mutableStateOf(AppTab.MAP)
	private val stacks = mutableStateMapOf<AppTab, List<TabRoute>>()

	var sheet by mutableStateOf(emptyList<SheetRoute>())
		private set
	val top: SheetRoute? get() = sheet.lastOrNull()
	val sheetState = SheetState()
	var isPickingFilter by mutableStateOf(false)

	// MARK: Onglets

	fun stack(tab: AppTab): List<TabRoute> = stacks[tab] ?: listOf(tab.root)

	fun open(tab: AppTab, vararg routes: TabRoute) {
		stacks[tab] = listOf(tab.root) + routes
		this.tab = tab
	}

	fun push(tab: AppTab, route: TabRoute) {
		stacks[tab] = stack(tab) + route
	}

	fun pop(tab: AppTab) {
		stacks[tab] = stack(tab).dropLast(1).ifEmpty { listOf(tab.root) }
	}

	// MARK: Feuille

	/** [zoom] visé, et non celui de l'instant : une mise à jour peut tomber en pleine animation. */
	data class Following(val journeyId: String, val zoom: Double)

	var following by mutableStateOf<Following?>(null)
	val isFollowing: Boolean get() = following != null && following?.journeyId == activeJourneyId

	/** Nul pendant qu'on consulte un arrêt empilé sur la fiche : la carte le montre, et revient au véhicule avec elle. */
	val accompanied: Following? get() = following?.takeIf { top == SheetRoute.Journey(it.journeyId) }

	val activeJourneyId: String? get() = sheet.filterIsInstance<SheetRoute.Journey>().lastOrNull()?.id
	val activeStopRef: String? get() = sheet.filterIsInstance<SheetRoute.Stop>().lastOrNull()?.ref

	/** Place que la feuille prend au bas de la carte. En grand, elle la cache toute : c'est la mi-hauteur qui compte. */
	val coveredHeight: Dp
		get() = if (sheet.isEmpty()) 0.dp else minOf(sheetState.heightOf(sheetState.detent), sheetState.heightOf(Detent.MEDIUM))

	fun openSheet(route: SheetRoute) {
		if (sheet.isEmpty()) sheetState.detent = if (route is SheetRoute.Journey) Detent.COMPACT else Detent.MEDIUM
		sheet = listOf(route)
		following = null
	}

	fun pushSheet(route: SheetRoute) {
		sheetState.detent = Detent.MEDIUM
		sheet = sheet + route
	}

	fun consult(stop: SheetRoute.Stop) {
		sheetState.detent = Detent.MEDIUM
		sheet = sheet.take(sheet.indexOfLast { it is SheetRoute.Journey } + 1) + stop
	}

	fun popSheet() {
		sheet = sheet.dropLast(1)
	}

	fun closeSheet() {
		sheet = emptyList()
		following = null
	}
}
