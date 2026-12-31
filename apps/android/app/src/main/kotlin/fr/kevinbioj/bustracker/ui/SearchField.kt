package fr.kevinbioj.bustracker.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.support.string

/** En millisecondes : une requête par mot saisi suffit, pas une par lettre. */
const val TYPING_PAUSE = 250L

class Search(val query: String, val prompt: String, val onChange: (String) -> Unit)

/** Barre de recherche de Material. La sienne ouvre une page de résultats ; ici, ils s'affichent dans l'écran même. */
@Composable
fun SearchField(search: Search, container: Color, modifier: Modifier = Modifier) {
	val focus = LocalFocusManager.current
	TextField(
		value = search.query,
		onValueChange = search.onChange,
		modifier = modifier.fillMaxWidth(),
		textStyle = Type.bodyLarge,
		placeholder = { Text(search.prompt, maxLines = 1, overflow = TextOverflow.Ellipsis) },
		leadingIcon = { Symbol(Symbols.search, 24.dp) },
		trailingIcon = if (search.query.isEmpty()) null else ({ BarButton(string(R.string.clear), Symbols.close) { search.onChange("") } }),
		keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
		keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
		singleLine = true,
		shape = CircleShape,
		colors = TextFieldDefaults.colors(
			focusedContainerColor = container,
			unfocusedContainerColor = container,
			focusedIndicatorColor = Color.Transparent,
			unfocusedIndicatorColor = Color.Transparent,
		),
	)
}
