package fr.kevinbioj.bustracker.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.ui.MenuItem
import fr.kevinbioj.bustracker.ui.MenuRow
import fr.kevinbioj.bustracker.ui.SwipeAction
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols

private val favoriteColor = Color(0xFFFFCC00)

@Composable
fun FavoriteMark() = Symbol(Symbols.star, 16.dp, favoriteColor, description = "Favori")

/** Rangée à mettre en favori d'un glissement ou par son menu, que [content] ouvre d'un appui long. */
@Composable
fun FavoriteRow(
	isFavorite: Boolean,
	onToggle: () -> Unit,
	trailing: SwipeAction? = null,
	menu: @Composable () -> Unit = {},
	content: @Composable (openMenu: () -> Unit) -> Unit,
) = MenuRow(
	leading = SwipeAction("Favori", if (isFavorite) Symbols.starSlashFilled else Symbols.star, favoriteColor, onToggle),
	trailing = trailing,
	menu = {
		menu()
		if (isFavorite) MenuItem("Retirer des favoris", Symbols.starSlash, onClick = onToggle)
		else MenuItem("Mettre en favori", Symbols.starOutline, onClick = onToggle)
	},
	content = content,
)
