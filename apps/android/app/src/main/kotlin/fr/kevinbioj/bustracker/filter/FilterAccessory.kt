package fr.kevinbioj.bustracker.filter

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.catalog.LineBadge
import fr.kevinbioj.bustracker.catalog.NetworkLogo
import fr.kevinbioj.bustracker.catalog.NotesButton
import fr.kevinbioj.bustracker.catalog.rememberNotes
import fr.kevinbioj.bustracker.support.plural
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.BarButton
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.scheme
import fr.kevinbioj.bustracker.ui.semibold
import fr.kevinbioj.bustracker.ui.tappable

/** Le filtre actif, posé sur la barre de navigation comme le lecteur d'une app de musique. */
@Composable
fun FilterAccessory() {
	val model = LocalModel.current
	val network = model.catalog.network(model.filter?.networkId)
	val lines = model.filteredLines
	Row(
		Modifier.fillMaxSize(),
		Arrangement.Start,
		Alignment.CenterVertically,
	) {
		Row(
			Modifier.weight(1f).fillMaxHeight().tappable { model.showOnMap(Route.LiveLines) }.padding(start = 16.dp),
			Arrangement.spacedBy(12.dp),
			Alignment.CenterVertically,
		) {
			if (lines.isEmpty()) NetworkLogo(network, Modifier.size(40.dp, 26.dp))
			else for (line in lines.take(3)) key(line.id) { LineBadge(line, 26.dp, 64.dp) }
			Column {
				Text(
					if (lines.size > 1) string(R.string.line_count, lines.size) else network?.name.orEmpty(),
					style = Type.bodyMedium.semibold, maxLines = 1, overflow = TextOverflow.Ellipsis,
				)
				model.filterCount?.let { count ->
					Text(
						plural(R.plurals.vehicles_displayed, count),
						color = scheme.onSurfaceVariant, style = Type.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
					)
				}
			}
		}
		NotesButton(rememberNotes(listOfNotNull(network?.id))) { open -> BarButton(string(R.string.network_notes), Symbols.info, open) }
		BarButton(string(R.string.remove_filter), Symbols.close, model::clearFilter)
	}
}
