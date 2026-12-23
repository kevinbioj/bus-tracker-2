package fr.kevinbioj.bustracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

class Search(val query: String, val prompt: String, val onChange: (String) -> Unit)

val SearchFieldHeight = 44.dp

@Composable
fun SearchField(search: Search, modifier: Modifier = Modifier, isGlass: Boolean = false) {
	val focus = LocalFocusManager.current
	BasicTextField(
		value = search.query,
		onValueChange = search.onChange,
		modifier = modifier.fillMaxWidth(),
		singleLine = true,
		textStyle = Type.body.copy(color = palette.label),
		cursorBrush = SolidColor(palette.accent),
		keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
		keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
		decorationBox = { field ->
			val surface = if (isGlass) Modifier.glass(CircleShape) else Modifier.background(palette.softFill, CircleShape)
			Row(
				Modifier.fillMaxWidth().height(if (isGlass) 48.dp else SearchFieldHeight).then(surface).padding(start = 12.dp, end = 8.dp),
				Arrangement.spacedBy(8.dp),
				Alignment.CenterVertically,
			) {
				Symbol(Symbols.search, 24.dp)
				Box(Modifier.weight(1f)) {
					if (search.query.isEmpty()) Text(search.prompt, color = palette.secondary, style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
					field()
				}
				if (search.query.isNotEmpty()) {
					Symbol(
						Symbols.clear, 22.dp, palette.secondary,
						Modifier.tappable { search.onChange("") }, "Effacer",
					)
				}
			}
		},
	)
}

