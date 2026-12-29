package fr.kevinbioj.bustracker.catalog

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.settings.Settings
import fr.kevinbioj.bustracker.ui.BarButton
import fr.kevinbioj.bustracker.ui.MenuItem
import fr.kevinbioj.bustracker.ui.MenuRow
import fr.kevinbioj.bustracker.ui.SwipeAction
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols

sealed interface Favorite {
	data class Network(val id: Int) : Favorite
	data class Line(val id: Int) : Favorite

	/** [ref] : celle d'une station. */
	data class Stop(val ref: String) : Favorite
	data class Platform(val ref: String, val station: String) : Favorite
}

fun Settings.isFavorite(favorite: Favorite): Boolean = when (favorite) {
	is Favorite.Network -> favorite.id in favoriteNetworks
	is Favorite.Line -> favorite.id in favoriteLines
	is Favorite.Stop -> favorite.ref in favoriteStops
	is Favorite.Platform -> favorite.ref in favoritePlatforms
}

fun Settings.toggle(favorite: Favorite) {
	when (favorite) {
		is Favorite.Network -> favoriteNetworks = favoriteNetworks.toggling(favorite.id)
		is Favorite.Line -> favoriteLines = favoriteLines.toggling(favorite.id)
		is Favorite.Stop -> {
			favoriteStops = favoriteStops.toggling(favorite.ref)
			favoritePlatforms = favoritePlatforms.filterValues { it != favorite.ref }
		}
		is Favorite.Platform -> if (isFavorite(favorite)) {
			favoritePlatforms -= favorite.ref
		} else {
			favoritePlatforms += favorite.ref to favorite.station
			favoriteStops -= favorite.station
		}
	}
}

private fun <T> Set<T>.toggling(id: T) = if (id in this) this - id else this + id

private val favoriteColor = Color(0xFFFFCC00)

@Composable
fun FavoriteMark(favorite: Favorite) {
	if (LocalModel.current.settings.isFavorite(favorite)) Symbol(Symbols.star, 16.dp, favoriteColor, description = "Favori")
}

@Composable
fun FavoriteBarButton(favorite: Favorite) {
	val settings = LocalModel.current.settings
	if (settings.isFavorite(favorite)) BarButton("Retirer des favoris", Symbols.star) { settings.toggle(favorite) }
	else BarButton("Mettre en favori", Symbols.starOutline) { settings.toggle(favorite) }
}

/** Rangée à mettre en favori d'un glissement ou par son menu, que [content] ouvre d'un appui long. */
@Composable
fun FavoriteRow(
	favorite: Favorite,
	trailing: SwipeAction? = null,
	menu: @Composable () -> Unit = {},
	content: @Composable (openMenu: () -> Unit) -> Unit,
) {
	val settings = LocalModel.current.settings
	val isFavorite = settings.isFavorite(favorite)
	val toggle = { settings.toggle(favorite) }
	MenuRow(
		leading = SwipeAction("Favori", if (isFavorite) Symbols.starOutline else Symbols.star, favoriteColor, toggle),
		trailing = trailing,
		menu = {
			menu()
			if (isFavorite) MenuItem("Retirer des favoris", Symbols.star, onClick = toggle)
			else MenuItem("Mettre en favori", Symbols.starOutline, onClick = toggle)
		},
		content = content,
	)
}
